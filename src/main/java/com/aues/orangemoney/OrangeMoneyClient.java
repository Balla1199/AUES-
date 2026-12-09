package com.aues.orangemoney;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Appels à l'API Orange Money Web Payment (api.orange.com) :
 * jeton OAuth2, création du paiement (webpayment) et vérification (transactionstatus).
 * À valider avec la documentation de votre compte marchand avant la mise en production.
 */
@Component
public class OrangeMoneyClient {

    /** Réponse de création : URL de la page Orange et jetons de suivi. */
    public record PaiementCree(String paymentUrl, String payToken, String notifToken) {}

    private final OrangeMoneyProperties config;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    private String jeton;
    private Instant expiration = Instant.EPOCH;

    public OrangeMoneyClient(OrangeMoneyProperties config) {
        this.config = config;
    }

    private String base() {
        return config.getApiUrl() + "/orange-money-webpay/" + config.getPays() + "/v1";
    }

    private synchronized String jeton() throws Exception {
        if (jeton != null && Instant.now().isBefore(expiration)) return jeton;
        String identifiants = Base64.getEncoder().encodeToString(
                (config.getClientId() + ":" + config.getClientSecret()).getBytes(StandardCharsets.UTF_8));
        HttpRequest req = HttpRequest.newBuilder(URI.create(config.getApiUrl() + "/oauth/v3/token"))
                .header("Authorization", "Basic " + identifiants)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
                .build();
        JsonNode rep = envoyer(req);
        jeton = rep.path("access_token").asText();
        expiration = Instant.now().plusSeconds(Math.max(60, rep.path("expires_in").asLong(3600) - 60));
        return jeton;
    }

    public PaiementCree creerPaiement(String orderId, long montant, String urlRetour,
                                      String urlAnnulation, String urlNotification) throws Exception {
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("merchant_key", config.getMerchantKey());
        corps.put("currency", config.getDevise());
        corps.put("order_id", orderId);
        corps.put("amount", montant);
        corps.put("return_url", urlRetour);
        corps.put("cancel_url", urlAnnulation);
        corps.put("notif_url", urlNotification);
        corps.put("lang", "fr");
        corps.put("reference", "AUES");
        JsonNode rep = envoyer(requeteJson("/webpayment", corps));
        return new PaiementCree(rep.path("payment_url").asText(), rep.path("pay_token").asText(),
                rep.path("notif_token").asText());
    }

    /** Statut côté Orange : SUCCESS, FAILED, PENDING, INITIATED, EXPIRED. */
    public JsonNode statut(String orderId, long montant, String payToken) throws Exception {
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("order_id", orderId);
        corps.put("amount", montant);
        corps.put("pay_token", payToken);
        return envoyer(requeteJson("/transactionstatus", corps));
    }

    private HttpRequest requeteJson(String chemin, Map<String, Object> corps) throws Exception {
        return HttpRequest.newBuilder(URI.create(base() + chemin))
                .header("Authorization", "Bearer " + jeton())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(20))
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corps)))
                .build();
    }

    private JsonNode envoyer(HttpRequest req) throws Exception {
        HttpResponse<String> rep = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (rep.statusCode() >= 300) {
            throw new IllegalStateException("Orange Money a répondu " + rep.statusCode() + " : " + rep.body());
        }
        return json.readTree(rep.body());
    }
}
