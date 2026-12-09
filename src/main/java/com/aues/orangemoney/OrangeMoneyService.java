package com.aues.orangemoney;

import com.aues.DTO.PayementDto;
import com.aues.entites.Facture;
import com.aues.entites.StatutFact;
import com.aues.services.PayementService;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Paiement d'une facture par Orange Money.
 * 1. initier : crée la transaction et renvoie l'URL de la page Orange (ou de la page de simulation) ;
 * 2. l'abonné valide avec son code Orange Money ;
 * 3. Orange notifie le backend (et/ou on interroge le statut) → le paiement est enregistré.
 */
@Service
public class OrangeMoneyService {

    private static final Logger log = LoggerFactory.getLogger(OrangeMoneyService.class);
    /** Au-delà, une transaction non validée est considérée expirée. */
    private static final Duration DUREE_VALIDITE = Duration.ofMinutes(30);

    private final TransactionOrangeMoneyRepository transactions;
    private final PayementService payementService;
    private final OrangeMoneyClient client;
    private final OrangeMoneyProperties config;

    public OrangeMoneyService(TransactionOrangeMoneyRepository transactions, PayementService payementService,
                              OrangeMoneyClient client, OrangeMoneyProperties config) {
        this.transactions = transactions;
        this.payementService = payementService;
        this.client = client;
        this.config = config;
    }

    public boolean estSimulation() {
        return config.estSimulation();
    }

    @Transactional
    public TransactionOrangeMoney initier(Facture facture, BigDecimal montant, String payeur, String urlRetour) {
        if (facture.getStatut() == StatutFact.Payee) {
            throw new IllegalArgumentException("La facture " + facture.getNumero() + " est déjà payée.");
        }
        if (montant == null || montant.signum() <= 0) {
            throw new IllegalArgumentException("Le montant doit être positif.");
        }
        if (montant.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("Orange Money n'accepte que des montants entiers (FCFA).");
        }
        if (montant.compareTo(facture.montantRestant()) > 0) {
            throw new IllegalArgumentException("Le montant dépasse le reste à payer ("
                    + facture.montantRestant().stripTrailingZeros().toPlainString() + " FCFA).");
        }

        TransactionOrangeMoney t = new TransactionOrangeMoney();
        t.setOrderId("AUES-" + facture.getId() + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        t.setFacture(facture);
        t.setMontant(montant);
        t.setPayeur(payeur);
        t.setUrlRetour(retourAutorise(urlRetour));
        String retour = urlDeRetour(t);

        if (config.estSimulation()) {
            t.setPayToken("SIM-" + UUID.randomUUID());
            t.setNotifToken("SIM-" + UUID.randomUUID());
            t.setPaymentUrl(config.getUrlPublique() + "/orange-money/simulation/" + t.getOrderId());
        } else {
            try {
                OrangeMoneyClient.PaiementCree cree = client.creerPaiement(t.getOrderId(), montant.longValueExact(),
                        retour, retour, config.getUrlPublique() + "/orange-money/notification");
                t.setPayToken(cree.payToken());
                t.setNotifToken(cree.notifToken());
                t.setPaymentUrl(cree.paymentUrl());
            } catch (Exception e) {
                log.error("Création du paiement Orange Money impossible", e);
                throw new IllegalStateException("Orange Money est indisponible pour le moment. Réessayez plus tard.");
            }
        }
        return transactions.save(t);
    }

    /** Ne garde l'URL de retour que si elle commence par un préfixe autorisé. */
    private String retourAutorise(String url) {
        if (url == null || url.isBlank()) return null;
        return config.getRetoursAutorises().stream().anyMatch(url::startsWith) ? url : null;
    }

    /** Page où revient l'abonné après Orange (le front vérifie alors le statut). */
    public String urlDeRetour(TransactionOrangeMoney t) {
        String base = t.getUrlRetour() != null ? t.getUrlRetour()
                : config.getUrlPublique() + "/orange-money/termine";
        return base + (base.contains("?") ? "&" : "?") + "om=" + t.getOrderId();
    }

    /**
     * Enregistre le résultat d'une transaction (idempotent : une transaction réussie
     * ne crée qu'un seul paiement, même si Orange notifie plusieurs fois).
     */
    // Pas de @Transactional ici : PayementService.save a sa propre transaction ; si elle échoue,
    // on doit encore pouvoir enregistrer l'échec (sinon « rollback-only » → erreur 500).
    public TransactionOrangeMoney enregistrerResultat(TransactionOrangeMoney t, String statutOrange, String txnid) {
        if (t.getStatut() != StatutTransaction.INITIEE) return t;
        if (txnid != null && !txnid.isBlank()) t.setTxnid(txnid);
        switch (statutOrange == null ? "" : statutOrange.toUpperCase()) {
            case "SUCCESS" -> {
                PayementDto dto = new PayementDto();
                dto.setIdFact(t.getFacture().getId());
                dto.setMontant(t.getMontant());
                dto.setMode("OrangeMoney");
                dto.setPayeur(t.getPayeur());
                try {
                    t.setPayementId(payementService.save(dto).getId());
                    t.setStatut(StatutTransaction.REUSSIE);
                } catch (RuntimeException e) {
                    // Ex. facture soldée entre-temps : l'argent est reçu mais à régulariser à la main.
                    log.warn("Paiement Orange Money {} reçu mais non imputable : {}", t.getOrderId(), e.getMessage());
                    t.setStatut(StatutTransaction.ECHOUEE);
                }
            }
            case "FAILED", "CANCELLED" -> t.setStatut(StatutTransaction.ECHOUEE);
            case "EXPIRED" -> t.setStatut(StatutTransaction.EXPIREE);
            default -> { /* INITIATED / PENDING : on attend */ }
        }
        return transactions.save(t);
    }

    /** Notification serveur à serveur envoyée par Orange (notif_url). */
    public void notification(String notifToken, String statut, String txnid) {
        transactions.findByNotifToken(notifToken).ifPresentOrElse(
                t -> enregistrerResultat(t, statut, txnid),
                () -> log.warn("Notification Orange Money avec un jeton inconnu ignorée"));
    }

    /** Statut à jour : interroge Orange si la transaction est encore en attente. */
    public TransactionOrangeMoney actualiser(TransactionOrangeMoney t) {
        if (t.getStatut() != StatutTransaction.INITIEE) return t;
        if (!config.estSimulation()) {
            try {
                JsonNode statut = client.statut(t.getOrderId(), t.getMontant().longValueExact(), t.getPayToken());
                t = enregistrerResultat(t, statut.path("status").asText(), statut.path("txnid").asText(null));
            } catch (Exception e) {
                log.warn("Statut Orange Money {} indisponible : {}", t.getOrderId(), e.getMessage());
            }
        }
        if (t.getStatut() == StatutTransaction.INITIEE
                && t.getCreeLe().plus(DUREE_VALIDITE).isBefore(Instant.now())) {
            t.setStatut(StatutTransaction.EXPIREE);
            t = transactions.save(t);
        }
        return t;
    }

    public TransactionOrangeMoney parOrderId(String orderId) {
        return transactions.findByOrderId(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Transaction introuvable."));
    }
}
