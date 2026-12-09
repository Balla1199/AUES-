package com.aues.orangemoney;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Migration unique au démarrage : sur les bases MySQL existantes, Hibernate avait créé
 * payement.mode en ENUM('Cheque','Especes','MobileMoney','Virement') et « ddl-auto=update »
 * ne modifie jamais une colonne existante. Sans cette migration, un paiement OrangeMoney
 * échoue (« Data truncated for column 'mode' »). Sans effet sur H2 ou si déjà migré.
 */
@Component
public class MigrationColonnesEnum implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationColonnesEnum.class);

    /** table, colonne, nouvelle définition. */
    private static final List<String[]> COLONNES = List.of(
            new String[]{"payement", "mode", "VARCHAR(20) NOT NULL"},
            new String[]{"transaction_orange_money", "statut", "VARCHAR(16) NOT NULL"});

    private final JdbcTemplate jdbc;

    public MigrationColonnesEnum(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (String[] c : COLONNES) {
            try {
                List<Map<String, Object>> type = jdbc.queryForList(
                        "SELECT column_type FROM information_schema.columns "
                                + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                        c[0], c[1]);
                if (!type.isEmpty() && String.valueOf(type.get(0).values().iterator().next())
                        .toLowerCase().startsWith("enum")) {
                    jdbc.execute("ALTER TABLE " + c[0] + " MODIFY " + c[1] + " " + c[2]);
                    log.info("Colonne {}.{} convertie d'ENUM en {}", c[0], c[1], c[2]);
                }
            } catch (Exception e) {
                // Base non MySQL (ex. H2 des tests) ou droits insuffisants : on n'insiste pas.
                log.debug("Migration {}.{} ignorée : {}", c[0], c[1], e.getMessage());
            }
        }
    }
}
