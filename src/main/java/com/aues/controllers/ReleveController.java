package com.aues.controllers;

import com.aues.DTO.ReleveDto;
import com.aues.ReleveRequest;
import com.aues.entites.Releve;
import com.aues.services.ReleveService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/releves")
public class ReleveController {
    @Autowired
    private ReleveService releveService;

    // Endpoint pour ajouter un relevé
    @PostMapping
    public ResponseEntity<String> ajouterReleve(@RequestBody ReleveDto releveRequest) {
        try {
            // Appeler le service pour ajouter le relevé
            releveService.ajouterReleve(releveRequest);
            return ResponseEntity.ok("Relevé ajouté avec succès.");
        } catch (Exception e) {
            return ResponseEntity.status(400).body("Erreur : " + e.getMessage());
        }
    }

    @GetMapping
    public ResponseEntity<List<Releve>> afficheReleve(){
        List<Releve> releves= this.releveService.afficherReleve();
        return ResponseEntity.ok(releves);
    }
    @GetMapping(path = "{id}")
    public ResponseEntity<?> chercher(@PathVariable int id){
        Releve relevebd = this.releveService.chercher(id);
        if (relevebd!=null){
            return ResponseEntity.ok(relevebd);
        } else {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Aucun relever trouvé avec l'ID " + id + ".");
        }
    }

    /** Correction : {"valLorsRelev": 125, "tarif": 250} (champs facultatifs). */
    @PutMapping(path = "{id}")
    public ResponseEntity<String> corriger(@PathVariable int id, @RequestBody java.util.Map<String, Double> corps) {
        try {
            Releve releve = this.releveService.corriger(id, corps.get("valLorsRelev"), corps.get("tarif"));
            if (releve == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Aucun relevé trouvé avec l'ID " + id + ".");
            }
            return ResponseEntity.ok("Relevé corrigé ; la facture a été recalculée.");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
    @DeleteMapping(path = "{id}")
    public ResponseEntity<String> supprimer(@PathVariable int id){
        Releve releve= this.releveService.supprimer(id);
        if (releve!=null){
            return ResponseEntity.ok("Le relever avec l'ID " + id + " a été supprimé avec succès.");
        } else {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Aucun relever trouvé avec l'ID " + id + " pour suppression.");
        }
    }
}
