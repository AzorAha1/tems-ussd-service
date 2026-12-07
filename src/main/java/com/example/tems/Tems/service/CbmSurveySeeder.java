package com.example.tems.Tems.service;

import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * On startup, saves the default questionnaire and quick survey if they are not in the database yet. It can never stop
 * the app from starting: if the tables are not there yet, or the database is not reachable, it logs a warning and the
 * survey menu simply shows no surveys until the tables exist.
 */
@Component
public class CbmSurveySeeder implements ApplicationRunner {
    private static final Logger LOG = Logger.getLogger(CbmSurveySeeder.class.getName());

    private final CbmSurveyService service;

    public CbmSurveySeeder(CbmSurveyService service) {
        this.service = service;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int created = service.seedDefaults();
            if (created > 0) LOG.info("Saved " + created + " default CBM survey form(s).");
        } catch (Exception e) {
            LOG.log(Level.WARNING, "CBM survey defaults were not saved (the survey tables may not exist yet): " + e);
        }
    }
}
