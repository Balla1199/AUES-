package com.aues.controllers;

import com.aues.DTO.AuthenticationDTO;
import com.aues.DTO.UtilisateurDTO;
import com.aues.entites.Compteur;
import com.aues.entites.Role;
import com.aues.entites.Utilisateur;
import com.aues.repositories.UtilisateurRepository;
import com.aues.securite.JwtService;
import com.aues.services.UtilisateurService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
//@RequestMapping("/api")
public class UtilisateurController {

    private final UtilisateurService utilisateurService;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final BCryptPasswordEncoder bCryptPasswordEncoder;

    @Autowired
    public UtilisateurController(UtilisateurService utilisateurService, JwtService jwtService, AuthenticationManager authenticationManager, BCryptPasswordEncoder bCryptPasswordEncoder) {
        this.utilisateurService = utilisateurService;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
        this.bCryptPasswordEncoder = bCryptPasswordEncoder;
    }

    @PostMapping("/connexion")
    public ResponseEntity<Map<String, String>> connexion(@RequestBody AuthenticationDTO authenticationDTO) {
        Authentication authenticate = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(authenticationDTO.username(), authenticationDTO.password())
        );

        if (authenticate.isAuthenticated()) {
            Map<String, String> jwt = jwtService.generate(authenticationDTO.username());
            return new ResponseEntity<>(jwt, HttpStatus.OK);
        }

        return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
    }

    @PostMapping("/inscrire")
    public ResponseEntity<String> inscrire(@RequestBody UtilisateurDTO utilisateur) {

        // Récupérer l'utilisateur connecté
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        UserDetails userDetails = (UserDetails) authentication.getPrincipal();

        // Vérifier si l'utilisateur connecté est un administrateur
        Utilisateur administrateur = utilisateurService.loadUserByUsername(userDetails.getUsername());
        if (administrateur.getRole() != Role.ADMINISTRATEUR) {
            return new ResponseEntity<>("Vous n'êtes pas autorisé à effectuer cette action.", HttpStatus.FORBIDDEN);
        }

        utilisateur.setPassword(bCryptPasswordEncoder.encode(utilisateur.getPassword()));
        try {
            utilisateurService.ajouterUtilisateur(utilisateur);
        } catch (IllegalArgumentException e) {
            return new ResponseEntity<>(e.getMessage(), HttpStatus.BAD_REQUEST);
        }
        return new ResponseEntity<>("Utilisateur inscrit avec succès.", HttpStatus.CREATED);
    }

    @PutMapping("/utilisateurs/{id}")
    public ResponseEntity<String> modifier(@PathVariable Integer id, @RequestBody UtilisateurDTO dto) {
        try {
            utilisateurService.modifier(id, dto);
            return ResponseEntity.ok("Utilisateur modifié avec succès.");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/utilisateurs/{id}")
    public ResponseEntity<String> supprimer(@PathVariable Integer id, Authentication authentication) {
        Utilisateur moi = utilisateurService.loadUserByUsername(authentication.getName());
        if (moi.getId().equals(id)) {
            return ResponseEntity.badRequest().body("Vous ne pouvez pas supprimer votre propre compte.");
        }
        try {
            utilisateurService.supprimer(id);
            return ResponseEntity.ok("Utilisateur supprimé ; ses compteurs ont été désactivés.");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    @GetMapping("/afficher")
    public ResponseEntity<List<Utilisateur>> afficher() {
        List<Utilisateur> utilisateurs = this.utilisateurService.afficher();
        return ResponseEntity.ok(utilisateurs);
    }
}
