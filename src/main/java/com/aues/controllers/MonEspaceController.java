package com.aues.controllers;

import com.aues.DTO.FactureDto;
import com.aues.DTO.PayementDto;
import com.aues.entites.Compteur;
import com.aues.entites.Facture;
import com.aues.entites.Releve;
import com.aues.entites.StatutFact;
import com.aues.entites.Utilisateur;
import com.aues.repositories.UtilisateurRepository;
import com.aues.services.PayementService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

/**
 * Espace de l'utilisateur connecté (client ou administrateur) :
 * il ne voit que ses propres compteurs, relevés, factures et paiements.
 */
@RestController
@RequestMapping("/mon-espace")
@Transactional(readOnly = true)
public class MonEspaceController {

    private final UtilisateurRepository utilisateurRepository;
    private final PayementService payementService;
    private final com.aues.services.UtilisateurService utilisateurService;
    private final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encodeur;
    private final com.aues.orangemoney.OrangeMoneyService orangeMoney;

    public MonEspaceController(UtilisateurRepository utilisateurRepository, PayementService payementService,
                               com.aues.services.UtilisateurService utilisateurService,
                               org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encodeur,
                               com.aues.orangemoney.OrangeMoneyService orangeMoney) {
        this.orangeMoney = orangeMoney;
        this.utilisateurRepository = utilisateurRepository;
        this.payementService = payementService;
        this.utilisateurService = utilisateurService;
        this.encodeur = encodeur;
    }

    /** Changement de mot de passe : {"ancien": "...", "nouveau": "..."}. */
    @PostMapping("/mot-de-passe")
    // Hors transaction : le service ouvre la sienne. Sinon une erreur métier (trop-payé,
    // mauvais mot de passe) marquait la transaction « rollback-only » et renvoyait une 500.
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResponseEntity<String> changerMotDePasse(@RequestBody Map<String, String> corps,
                                                    Authentication authentication) {
        try {
            utilisateurService.changerMotDePasse(authentication.getName(),
                    corps.get("ancien"), corps.get("nouveau"), encodeur);
            return ResponseEntity.ok("Mot de passe modifié.");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /** Une facture de l'utilisateur (vue imprimable). */
    @GetMapping("/factures/{id}")
    public ResponseEntity<?> facture(@PathVariable Integer id, Authentication authentication) {
        return mesFactures(moi(authentication)).stream()
                .filter(f -> f.getId().equals(id))
                .findFirst()
                .<ResponseEntity<?>>map(f -> ResponseEntity.ok(FactureDto.Collects(f)))
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).body("Facture introuvable."));
    }

    private Utilisateur moi(Authentication authentication) {
        return utilisateurRepository.findByTelephone(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Utilisateur connecté introuvable."));
    }

    private List<Releve> mesReleves(Utilisateur u) {
        List<Releve> releves = new ArrayList<>();
        for (Compteur c : u.getCompteurs()) {
            releves.addAll(c.getReleve());
        }
        releves.sort(Comparator.comparing(Releve::getDate, Comparator.nullsLast(Comparator.reverseOrder())));
        return releves;
    }

    private List<Facture> mesFactures(Utilisateur u) {
        List<Facture> factures = new ArrayList<>();
        for (Releve r : mesReleves(u)) {
            if (r.getFacture() != null) factures.add(r.getFacture());
        }
        return factures;
    }

    /** Profil : sert aussi au frontend pour connaître le rôle après la connexion. */
    @GetMapping("/profil")
    public Map<String, Object> profil(Authentication authentication) {
        Utilisateur u = moi(authentication);
        Map<String, Object> profil = new LinkedHashMap<>();
        profil.put("id", u.getId());
        profil.put("nom", u.getNom());
        profil.put("telephone", u.getTelephone());
        profil.put("adresse", u.getAdresse());
        profil.put("role", u.getRole() != null ? u.getRole().name() : null);
        return profil;
    }

    /** Chiffres clés affichés sur l'accueil du client. */
    @GetMapping("/resume")
    public Map<String, Object> resume(Authentication authentication) {
        Utilisateur u = moi(authentication);
        List<Facture> factures = mesFactures(u);
        double consommation = mesReleves(u).stream()
                .mapToDouble(r -> r.getUnite_consomme() != null ? r.getUnite_consomme() : 0).sum();
        BigDecimal impaye = factures.stream().map(Facture::montantRestant).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paye = factures.stream().map(Facture::getMontantPaye).reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> resume = new LinkedHashMap<>();
        resume.put("nbCompteurs", u.getCompteurs().size());
        resume.put("consommationTotale", consommation);
        resume.put("nbFactures", factures.size());
        resume.put("nbFacturesImpayees", factures.stream().filter(f -> f.getStatut() == StatutFact.Impayee).count());
        resume.put("montantImpaye", impaye);
        resume.put("montantPaye", paye);
        return resume;
    }

    @GetMapping("/compteurs")
    public List<Map<String, Object>> compteurs(Authentication authentication) {
        List<Map<String, Object>> resultat = new ArrayList<>();
        for (Compteur c : moi(authentication).getCompteurs()) {
            Map<String, Object> ligne = new LinkedHashMap<>();
            ligne.put("id", c.getId());
            ligne.put("code", c.getCode());
            ligne.put("valeur", c.getCpteurChiffre());
            ligne.put("statut", c.getStatut() != null ? c.getStatut().name() : null);
            resultat.add(ligne);
        }
        return resultat;
    }

    @GetMapping("/releves")
    public List<Map<String, Object>> releves(Authentication authentication) {
        List<Map<String, Object>> resultat = new ArrayList<>();
        for (Releve r : mesReleves(moi(authentication))) {
            Map<String, Object> ligne = new LinkedHashMap<>();
            ligne.put("id", r.getId());
            ligne.put("date", r.getDate());
            ligne.put("numeroCompteur", r.getCompteur() != null ? r.getCompteur().getCode() : null);
            ligne.put("valeur", r.getValLorsRelev());
            ligne.put("unites", r.getUnite_consomme());
            ligne.put("tarif", r.getTarif());
            resultat.add(ligne);
        }
        return resultat;
    }

    @GetMapping("/factures")
    public List<FactureDto> factures(Authentication authentication) {
        return mesFactures(moi(authentication)).stream().map(FactureDto::Collects).toList();
    }

    @GetMapping("/payements")
    public List<PayementDto> payements(Authentication authentication) {
        List<PayementDto> resultat = new ArrayList<>();
        for (Facture f : mesFactures(moi(authentication))) {
            payementService.listerEntitesParFacture(f.getId()).forEach(p -> resultat.add(PayementDto.Collects(p)));
        }
        resultat.sort(Comparator.comparing(PayementDto::getDate, Comparator.nullsLast(Comparator.reverseOrder())));
        return resultat;
    }

    /**
     * Paiement Orange Money d'une de SES factures : {"montant": 2000, "urlRetour": "..."}.
     * Renvoie l'URL de la page Orange où l'abonné valide avec son code.
     * (L'ancien paiement « auto-déclaré » est supprimé : un abonné ne peut plus
     * marquer une facture payée sans que l'argent soit réellement reçu.)
     */
    @PostMapping("/factures/{id}/orange-money")
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResponseEntity<?> payerOrangeMoney(@PathVariable Integer id, @RequestBody Map<String, Object> corps,
                                              Authentication authentication) {
        Utilisateur u = moi(authentication);
        Facture facture = mesFactures(u).stream().filter(f -> f.getId().equals(id)).findFirst().orElse(null);
        if (facture == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Cette facture ne vous appartient pas.");
        }
        try {
            BigDecimal montant = new BigDecimal(String.valueOf(corps.get("montant")));
            String retour = corps.get("urlRetour") != null ? String.valueOf(corps.get("urlRetour")) : null;
            var t = orangeMoney.initier(facture, montant, u.getNom(), retour);
            Map<String, Object> rep = new LinkedHashMap<>();
            rep.put("orderId", t.getOrderId());
            rep.put("paymentUrl", t.getPaymentUrl());
            rep.put("simulation", orangeMoney.estSimulation());
            return ResponseEntity.ok(rep);
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body("Montant invalide.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /** Statut d'un paiement Orange Money de l'abonné (interroge Orange s'il est en attente). */
    @GetMapping("/orange-money/{orderId}")
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResponseEntity<?> statutOrangeMoney(@PathVariable String orderId, Authentication authentication) {
        Utilisateur u = moi(authentication);
        try {
            var t = orangeMoney.parOrderId(orderId);
            boolean estAMoi = mesFactures(u).stream().anyMatch(f -> f.getId().equals(t.getFacture().getId()));
            if (!estAMoi) return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Transaction introuvable.");
            var maj = orangeMoney.actualiser(t);
            Map<String, Object> rep = new LinkedHashMap<>();
            rep.put("orderId", maj.getOrderId());
            rep.put("statut", maj.getStatut().name());
            rep.put("montant", maj.getMontant());
            rep.put("facture", maj.getFacture().getNumero());
            return ResponseEntity.ok(rep);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }
}
