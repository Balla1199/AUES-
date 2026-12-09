package com.aues.orangemoney;

/** Cycle de vie d'un paiement Orange Money. */
public enum StatutTransaction {
    /** Créée, l'abonné doit valider sur la page Orange. */
    INITIEE,
    /** Orange a confirmé : le paiement est enregistré sur la facture. */
    REUSSIE,
    /** Refusée ou annulée par l'abonné. */
    ECHOUEE,
    /** Non validée à temps. */
    EXPIREE
}
