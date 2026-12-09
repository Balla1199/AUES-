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

        // Paiement partiel, trop-payé refusé, puis solde
        mvc.perform(avec(post("/mon-espace/factures/" + idFacture + "/payer"), abonne)
                        .content("{\"montant\":1000,\"mode\":\"MobileMoney\"}"))
                .andExpect(status().isOk());
        mvc.perform(avec(post("/mon-espace/factures/" + idFacture + "/payer"), abonne)
                        .content("{\"montant\":5000,\"mode\":\"MobileMoney\"}"))
                .andExpect(status().isBadRequest());
        // Relevé payé en partie : plus corrigeable
        mvc.perform(avec(put("/releves/" + idReleve), admin).content("{\"valLorsRelev\":120}"))
                .andExpect(status().isBadRequest());
        mvc.perform(avec(post("/mon-espace/factures/" + idFacture + "/payer"), abonne)
                        .content("{\"montant\":1500,\"mode\":\"Virement\"}"))
                .andExpect(status().isOk());
        assertThat(lire(avec(get("/mon-espace/factures/" + idFacture), abonne)).get("statut").asText())
                .isEqualTo("Payee");
        assertThat(lire(avec(get("/mon-espace/payements"), abonne))).hasSize(2);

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
