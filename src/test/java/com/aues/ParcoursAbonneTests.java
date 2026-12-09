package com.aues;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Parcours complet sur une base H2 en mémoire :
 * admin (compteur, abonné, relevé, correction) puis abonné (espace, paiement, mot de passe).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ParcoursAbonneTests {

    @Autowired
    MockMvc mvc;

    final ObjectMapper json = new ObjectMapper();

    private String jeton(String telephone, String motDePasse) throws Exception {
        String corps = mvc.perform(post("/connexion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + telephone + "\",\"password\":\"" + motDePasse + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(corps).get("bearer").asText();
    }

    private MockHttpServletRequestBuilder avec(MockHttpServletRequestBuilder req, String jeton) {
        return req.header("Authorization", "Bearer " + jeton).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode lire(MockHttpServletRequestBuilder req) throws Exception {
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Lance un paiement Orange Money puis le valide (ok) ou l'annule (ko) sur la page simulée. */
    private String payerOrangeMoney(String jeton, int idFacture, int montant, String decision) throws Exception {
        JsonNode rep = lire(avec(post("/mon-espace/factures/" + idFacture + "/orange-money"), jeton)
                .content("{\"montant\":" + montant + ",\"urlRetour\":\"http://localhost:4200/espace/factures\"}"));
        String orderId = rep.get("orderId").asText();
        assertThat(rep.get("paymentUrl").asText()).endsWith("/orange-money/simulation/" + orderId);
        mvc.perform(get("/orange-money/simulation/" + orderId)).andExpect(status().isOk());
        mvc.perform(post("/orange-money/simulation/" + orderId).param("decision", decision))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "http://localhost:4200/espace/factures?om=" + orderId));
        return orderId;
    }

    @Test
    @Order(1)
    void connexionRefuseeAvecMauvaisMotDePasse() throws Exception {
        mvc.perform(post("/connexion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"0123456789\",\"password\":\"faux\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/compteur")).andExpect(status().isForbidden());
    }

    @Test
    @Order(2)
    void parcoursAdministrateurPuisAbonne() throws Exception {
        String admin = jeton("0123456789", "admin123");
        assertThat(lire(avec(get("/mon-espace/profil"), admin)).get("role").asText()).isEqualTo("ADMINISTRATEUR");

        // Compteur libre puis abonné rattaché à ce compteur
        mvc.perform(avec(post("/compteur"), admin)
                        .content("{\"code\":\"T-001\",\"cpteurChiffre\":100,\"statut\":\"Inactive\"}"))
                .andExpect(status().isCreated());
        mvc.perform(avec(post("/inscrire"), admin).content(
                        "{\"nom\":\"Awa\",\"adresse\":\"Bamako\",\"telephone\":\"70001111\",\"password\":\"secret1\","
                                + "\"role\":\"CLIENT\",\"numeroCompteur\":\"T-001\"}"))
                .andExpect(status().isCreated());
        // Téléphone en double : erreur lisible (400), plus de 500
        mvc.perform(avec(post("/inscrire"), admin).content(
                        "{\"nom\":\"Bis\",\"adresse\":\"x\",\"telephone\":\"70001111\",\"password\":\"secret1\",\"role\":\"CLIENT\"}"))
                .andExpect(status().isBadRequest());

        // Relevé saisi avec une erreur, puis corrigé : facture recalculée
        mvc.perform(avec(post("/releves"), admin)
                        .content("{\"numero_compteur\":\"T-001\",\"valLorsRelev\":130,\"tarif\":250}"))
                .andExpect(status().isOk());
        JsonNode releves = lire(avec(get("/releves"), admin));
        int idReleve = releves.get(releves.size() - 1).get("id").asInt();
        mvc.perform(avec(put("/releves/" + idReleve), admin).content("{\"valLorsRelev\":110,\"tarif\":250}"))
                .andExpect(status().isOk());
        mvc.perform(avec(put("/releves/" + idReleve), admin).content("{\"valLorsRelev\":90}"))
                .andExpect(status().isBadRequest()); // inférieur à l'index précédent (100)

        // Espace abonné : ses données seulement, pas la gestion
        String abonne = jeton("70001111", "secret1");
        mvc.perform(avec(get("/compteur"), abonne)).andExpect(status().isForbidden());
        JsonNode resume = lire(avec(get("/mon-espace/resume"), abonne));
        assertThat(resume.get("consommationTotale").asDouble()).isEqualTo(10.0);
        assertThat(resume.get("montantImpaye").asDouble()).isEqualTo(2500.0);
        JsonNode factures = lire(avec(get("/mon-espace/factures"), abonne));
        assertThat(factures).hasSize(1);
        int idFacture = factures.get(0).get("id").asInt();

        // Orange Money (mode simulation) : paiement partiel, trop-payé refusé, annulation, solde
        String om1 = payerOrangeMoney(abonne, idFacture, 1000, "ok");
        assertThat(lire(avec(get("/mon-espace/orange-money/" + om1), abonne)).get("statut").asText())
                .isEqualTo("REUSSIE");
        mvc.perform(avec(post("/mon-espace/factures/" + idFacture + "/orange-money"), abonne)
                        .content("{\"montant\":5000}"))
                .andExpect(status().isBadRequest());
        // Une notification rejouée ne crée pas de second paiement
        mvc.perform(post("/orange-money/simulation/" + om1).param("decision", "ok"))
                .andExpect(status().isSeeOther());
        // Relevé payé en partie : plus corrigeable
        mvc.perform(avec(put("/releves/" + idReleve), admin).content("{\"valLorsRelev\":120}"))
                .andExpect(status().isBadRequest());
        String omAnnule = payerOrangeMoney(abonne, idFacture, 1500, "ko");
        assertThat(lire(avec(get("/mon-espace/orange-money/" + omAnnule), abonne)).get("statut").asText())
                .isEqualTo("ECHOUEE");
        payerOrangeMoney(abonne, idFacture, 1500, "ok");
        assertThat(lire(avec(get("/mon-espace/factures/" + idFacture), abonne)).get("statut").asText())
                .isEqualTo("Payee");
        JsonNode paiements = lire(avec(get("/mon-espace/payements"), abonne));
        assertThat(paiements).hasSize(2);
        assertThat(paiements.get(0).get("mode").asText()).isEqualTo("OrangeMoney");
        // Plus de paiement « auto-déclaré » sans argent reçu
        mvc.perform(avec(post("/mon-espace/factures/" + idFacture + "/payer"), abonne)
                        .content("{\"montant\":10,\"mode\":\"Virement\"}"))
                .andExpect(status().is4xxClientError());
        // Notification avec un jeton inconnu : ignorée sans erreur
        mvc.perform(post("/orange-money/notification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUCCESS\",\"notif_token\":\"inconnu\"}"))
                .andExpect(status().isOk());

        // Changement de mot de passe
        mvc.perform(avec(post("/mon-espace/mot-de-passe"), abonne).content("{\"ancien\":\"mauvais\",\"nouveau\":\"nouveau1\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(avec(post("/mon-espace/mot-de-passe"), abonne).content("{\"ancien\":\"secret1\",\"nouveau\":\"nouveau1\"}"))
                .andExpect(status().isOk());
        jeton("70001111", "nouveau1");

        // Le hash du mot de passe n'est jamais renvoyé
        assertThat(mvc.perform(avec(get("/afficher"), admin)).andReturn().getResponse().getContentAsString())
                .doesNotContain("password");

        // Suppression de l'abonné : son compteur est conservé et redevient libre
        JsonNode utilisateurs = lire(avec(get("/afficher"), admin));
        int idAbonne = 0;
        for (JsonNode u : utilisateurs) if (u.get("telephone").asText().equals("70001111")) idAbonne = u.get("id").asInt();
        mvc.perform(avec(delete("/utilisateurs/" + idAbonne), admin)).andExpect(status().isOk());
        JsonNode compteurs = lire(avec(get("/compteur"), admin));
        boolean libre = false;
        for (JsonNode c : compteurs) if (c.get("code").asText().equals("T-001")) libre = c.get("statut").asText().equals("Inactive");
        assertThat(libre).isTrue();
    }
}
