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

    public MonEspaceController(UtilisateurRepository utilisateurRepository, PayementService payementService) {
        this.utilisateurRepository = utilisateurRepository;
        this.payementService = payementService;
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

    /** Le client règle une de SES factures (Mobile Money par défaut). */
    @PostMapping("/factures/{id}/payer")
    @Transactional
    public ResponseEntity<?> payer(@PathVariable Integer id, @RequestBody PayementDto demande,
                                   Authentication authentication) {
        Utilisateur u = moi(authentication);
        boolean estAMoi = mesFactures(u).stream().anyMatch(f -> f.getId().equals(id));
        if (!estAMoi) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Cette facture ne vous appartient pas.");
        }
        demande.setIdFact(id);
        if (demande.getMode() == null || demande.getMode().isBlank()) demande.setMode("MobileMoney");
        demande.setPayeur(u.getNom());
        try {
            return ResponseEntity.ok(payementService.save(demande));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
