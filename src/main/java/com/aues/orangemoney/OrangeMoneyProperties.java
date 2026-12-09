package com.aues.orangemoney;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuration Orange Money (préfixe « orange-money » dans application.properties).
 * Les identifiants marchands viennent du portail developer.orange.com (API « Orange Money Web Payment »).
 */
@ConfigurationProperties(prefix = "orange-money")
public class OrangeMoneyProperties {

    /** simulation (par défaut, aucun appel à Orange) | orange (API réelle : sandbox ou production). */
    private String mode = "simulation";
    private String apiUrl = "https://api.orange.com";
    /** Segment pays de l'URL : « dev » pour le bac à sable, code pays en production (ex. « ml »). */
    private String pays = "dev";
    /** Devise : « OUV » en bac à sable, « XOF » en production. */
    private String devise = "OUV";
    private String clientId = "";
    private String clientSecret = "";
    private String merchantKey = "";
    /** Adresse publique du backend (Orange y envoie la notification). */
    private String urlPublique = "http://localhost:8081";
    /** Préfixes d'URL de retour acceptés (évite les redirections vers un autre site). */
    private List<String> retoursAutorises = new ArrayList<>(List.of("http://localhost:4200", "http://localhost:4300"));

    public boolean estSimulation() { return !"orange".equalsIgnoreCase(mode); }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getApiUrl() { return apiUrl; }
    public void setApiUrl(String apiUrl) { this.apiUrl = apiUrl; }
    public String getPays() { return pays; }
    public void setPays(String pays) { this.pays = pays; }
    public String getDevise() { return devise; }
    public void setDevise(String devise) { this.devise = devise; }
    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public String getClientSecret() { return clientSecret; }
    public void setClientSecret(String clientSecret) { this.clientSecret = clientSecret; }
    public String getMerchantKey() { return merchantKey; }
    public void setMerchantKey(String merchantKey) { this.merchantKey = merchantKey; }
    public String getUrlPublique() { return urlPublique; }
    public void setUrlPublique(String urlPublique) { this.urlPublique = urlPublique; }
    public List<String> getRetoursAutorises() { return retoursAutorises; }
    public void setRetoursAutorises(List<String> retoursAutorises) { this.retoursAutorises = retoursAutorises; }
}
