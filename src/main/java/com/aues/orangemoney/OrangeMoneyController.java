package com.aues.orangemoney;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

import java.util.Map;

/**
 * Points d'entrée publics (sans JWT) appelés par Orange ou par le navigateur de l'abonné.
 * La page /simulation n'existe qu'en mode simulation : elle imite la page de paiement Orange.
 */
@RestController
@RequestMapping("/orange-money")
public class OrangeMoneyController {

    private final OrangeMoneyService service;

    public OrangeMoneyController(OrangeMoneyService service) {
        this.service = service;
    }

    /** Notification d'Orange : {"status":"SUCCESS","notif_token":"...","txnid":"..."}. */
    @PostMapping("/notification")
    public ResponseEntity<Void> notification(@RequestBody Map<String, Object> corps) {
        service.notification(String.valueOf(corps.get("notif_token")), String.valueOf(corps.get("status")),
                corps.get("txnid") != null ? String.valueOf(corps.get("txnid")) : null);
        return ResponseEntity.ok().build();
    }

    @GetMapping(value = "/simulation/{orderId}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> pageSimulation(@PathVariable String orderId) {
        if (!service.estSimulation()) return ResponseEntity.notFound().build();
        TransactionOrangeMoney t;
        try {
            t = service.parOrderId(orderId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Transaction introuvable.");
        }
        String id = HtmlUtils.htmlEscape(orderId);
        String montant = HtmlUtils.htmlEscape(t.getMontant().stripTrailingZeros().toPlainString());
        String facture = HtmlUtils.htmlEscape(t.getFacture().getNumero());
        String deja = t.getStatut() == StatutTransaction.INITIEE ? "" :
                "<p class='info'>Cette transaction est déjà traitée (" + t.getStatut() + ").</p>";
        String page = """
                <!doctype html><html lang="fr"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Orange Money — simulation</title>
                <style>
                  body{font-family:Arial,sans-serif;background:#f4f4f4;margin:0;display:flex;justify-content:center}
                  .carte{background:#fff;max-width:380px;width:100%%;margin:24px 16px;border-radius:12px;overflow:hidden;box-shadow:0 2px 8px #0002}
                  .haut{background:#ff7900;color:#fff;padding:18px 20px;font-size:20px;font-weight:bold}
                  .sim{background:#fff3cd;color:#7a5a00;padding:8px 20px;font-size:13px}
                  .corps{padding:20px}
                  .montant{font-size:30px;font-weight:bold;margin:6px 0 2px}
                  label{display:block;margin-top:16px;font-size:14px}
                  input{width:100%%;box-sizing:border-box;padding:10px;margin-top:6px;border:1px solid #ccc;border-radius:8px;font-size:16px}
                  button{width:100%%;padding:13px;border:none;border-radius:8px;font-size:16px;margin-top:12px;cursor:pointer}
                  .ok{background:#ff7900;color:#fff}.ko{background:#eee;color:#333}
                  .info{background:#e8f4ff;padding:10px;border-radius:8px}
                </style></head><body><div class="carte">
                <div class="haut">Orange Money</div>
                <div class="sim">Mode SIMULATION — aucun argent n'est débité.</div>
                <div class="corps">
                  <div>Paiement à AUES — facture %s</div>
                  <div class="montant">%s FCFA</div>
                  %s
                  <form method="post" action="%s">
                    <label>Numéro Orange Money<input name="telephone" inputmode="tel" placeholder="7X XX XX XX"></label>
                    <label>Code secret<input name="code" type="password" inputmode="numeric" placeholder="••••"></label>
                    <button class="ok" name="decision" value="ok">Valider le paiement</button>
                    <button class="ko" name="decision" value="ko">Annuler</button>
                  </form>
                </div></div></body></html>
                """.formatted(facture, montant, deja, id);
        // action = l'identifiant seul : URL relative, valable quelle que soit l'adresse du serveur
        // (ex. 10.0.2.2 depuis l'émulateur Android).
        return ResponseEntity.ok(page);
    }

    /** Résultat de la simulation, puis retour vers l'application (comme le ferait Orange). */
    @PostMapping("/simulation/{orderId}")
    public ResponseEntity<Void> validerSimulation(@PathVariable String orderId,
                                                  @RequestParam(defaultValue = "ko") String decision) {
        if (!service.estSimulation()) return ResponseEntity.notFound().build();
        TransactionOrangeMoney t = service.parOrderId(orderId);
        service.enregistrerResultat(t, "ok".equals(decision) ? "SUCCESS" : "FAILED", "SIM-TXN-" + orderId);
        // Sans URL de retour (application mobile) : page de fin relative au serveur.
        String retour = t.getUrlRetour() != null ? service.urlDeRetour(t) : "../termine?om=" + orderId;
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, retour).build();
    }

    /** Page de fin quand aucune URL de retour n'a été fournie (ex. application mobile). */
    @GetMapping(value = "/termine", produces = MediaType.TEXT_HTML_VALUE)
    public String termine() {
        return "<!doctype html><html lang='fr'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1'></head>"
                + "<body style='font-family:Arial;text-align:center;padding:40px'>"
                + "<h2>Paiement terminé</h2><p>Vous pouvez revenir dans l'application AUES.</p></body></html>";
    }
}
