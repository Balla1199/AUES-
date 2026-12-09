package com.aues.services;

import com.aues.DTO.ReleveDto;
import com.aues.TypeStatut;
import com.aues.entites.Compteur;
import com.aues.entites.Facture;
import com.aues.entites.Releve;
import com.aues.repositories.CompteurRepository;
import com.aues.repositories.ReleveRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

@Service
public class ReleveService {

    private final ReleveRepository releveRepository;
    private final CompteurRepository compteurRepository;
    private final CompteurService compteurService;
    private final FactureService factureService;

    public ReleveService(ReleveRepository releveRepository,
                         CompteurRepository compteurRepository,
                         CompteurService compteurService,
                         FactureService factureService) {
        this.releveRepository = releveRepository;
        this.compteurRepository = compteurRepository;
        this.compteurService = compteurService;
        this.factureService = factureService;
    }

    @Transactional
    public ReleveDto ajouterReleve(ReleveDto dto) {
        if (dto != null ) {
            Compteur compteur = compteurService.ChercherCode(dto.getNumero_compteur());
            if (compteur == null) {
                throw new RuntimeException("Compteur non trouvé avec le numéro : " + dto.getNumero_compteur());
            }
            if (compteur.getCpteurChiffre() >= dto.getValLorsRelev()) {
                throw new RuntimeException("Enregistrement impossible : valeur inférieure au compteur actuel");
            }
            Releve releve = ReleveDto.Register(dto);
            releve.setCompteur(compteur);
            releve.setUnite_consomme((dto.getValLorsRelev() - compteur.getCpteurChiffre()));
            releve = releveRepository.save(releve);

            // Facture générée selon la conception fusion (montant = unités × tarif,
            // numérotation, échéance) — une seule facture par relevé.
            factureService.generer(releve.getId());

            compteur.setCpteurChiffre(dto.getValLorsRelev());
            compteur.getReleve().add(releve);
            compteurService.ajouter(compteur);

            return ReleveDto.Collects(releve);
        }
        throw new RuntimeException("La valeur de relevé est null");
    }


    public List<Releve> afficherReleve(){
        return (List<Releve>) this.releveRepository.findAll();
    }

    public Releve chercher(int id){
        Optional<Releve> relevebd = this.releveRepository.findById(id);
        return relevebd.orElse(null);
    }

    /**
     * Corrige l'index relevé et/ou le tarif d'un relevé saisi par erreur.
     * Autorisé seulement pour le DERNIER relevé du compteur et si sa facture n'a reçu
     * aucun paiement : unités, index du compteur et montant de la facture sont recalculés.
     * Renvoie null si le relevé n'existe pas.
     */
    @Transactional
    public Releve corriger(int id, Double nouvelIndex, Double nouveauTarif) {
        Releve releve = this.chercher(id);
        if (releve == null) return null;
        Compteur compteur = releve.getCompteur();
        boolean dernier = compteur.getReleve().stream()
                .allMatch(r -> r.getId() <= releve.getId());
        if (!dernier) {
            throw new IllegalArgumentException("Seul le dernier relevé du compteur peut être corrigé.");
        }
        Facture facture = releve.getFacture();
        if (facture != null && facture.getMontantPaye().signum() > 0) {
            throw new IllegalArgumentException("Correction impossible : la facture a déjà reçu un paiement.");
        }
        double indexPrecedent = releve.getValLorsRelev() - releve.getUnite_consomme();
        double index = nouvelIndex != null ? nouvelIndex : releve.getValLorsRelev();
        if (index <= indexPrecedent) {
            throw new IllegalArgumentException(
                    "L'index doit être supérieur à l'index précédent (" + indexPrecedent + ").");
        }
        if (nouveauTarif != null) {
            if (nouveauTarif <= 0) throw new IllegalArgumentException("Le tarif doit être positif.");
            releve.setTarif(nouveauTarif);
        }
        releve.setValLorsRelev(index);
        releve.setUnite_consomme(index - indexPrecedent);
        releveRepository.save(releve);

        compteur.setCpteurChiffre(index);
        compteurRepository.save(compteur);

        if (facture != null) {
            facture.setMontant(java.math.BigDecimal.valueOf(releve.getUnite_consomme())
                    .multiply(java.math.BigDecimal.valueOf(releve.getTarif())));
            facture.recalculerStatut();
            factureService.enregistrer(facture);
        }
        return releve;
    }



    public Releve supprimer(int id){
        Releve releve1=this.chercher(id);
        if (releve1!=null){
            this.releveRepository.delete(releve1);
        }
        return releve1;
    }
}
