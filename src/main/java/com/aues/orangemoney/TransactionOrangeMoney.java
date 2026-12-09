package com.aues.orangemoney;

import com.aues.entites.Facture;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/** Trace d'un paiement Orange Money (une ligne par tentative). */
@Entity
@Table(name = "transaction_orange_money")
public class TransactionOrangeMoney {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    /** Identifiant envoyé à Orange (order_id), unique. */
    @Column(nullable = false, unique = true, length = 64)
    private String orderId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "facture_id")
    private Facture facture;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal montant;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private StatutTransaction statut = StatutTransaction.INITIEE;

    private String payToken;
    private String notifToken;
    /** Référence de la transaction côté Orange. */
    private String txnid;
    @Column(length = 512)
    private String paymentUrl;
    @Column(length = 512)
    private String urlRetour;
    private String payeur;
    /** Paiement AUES créé une fois la transaction réussie. */
    private Integer payementId;

    private Instant creeLe = Instant.now();
    private Instant majLe = Instant.now();

    public Integer getId() { return id; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public Facture getFacture() { return facture; }
    public void setFacture(Facture facture) { this.facture = facture; }
    public BigDecimal getMontant() { return montant; }
    public void setMontant(BigDecimal montant) { this.montant = montant; }
    public StatutTransaction getStatut() { return statut; }
    public void setStatut(StatutTransaction statut) { this.statut = statut; this.majLe = Instant.now(); }
    public String getPayToken() { return payToken; }
    public void setPayToken(String payToken) { this.payToken = payToken; }
    public String getNotifToken() { return notifToken; }
    public void setNotifToken(String notifToken) { this.notifToken = notifToken; }
    public String getTxnid() { return txnid; }
    public void setTxnid(String txnid) { this.txnid = txnid; }
    public String getPaymentUrl() { return paymentUrl; }
    public void setPaymentUrl(String paymentUrl) { this.paymentUrl = paymentUrl; }
    public String getUrlRetour() { return urlRetour; }
    public void setUrlRetour(String urlRetour) { this.urlRetour = urlRetour; }
    public String getPayeur() { return payeur; }
    public void setPayeur(String payeur) { this.payeur = payeur; }
    public Integer getPayementId() { return payementId; }
    public void setPayementId(Integer payementId) { this.payementId = payementId; }
    public Instant getCreeLe() { return creeLe; }
    public Instant getMajLe() { return majLe; }
}
