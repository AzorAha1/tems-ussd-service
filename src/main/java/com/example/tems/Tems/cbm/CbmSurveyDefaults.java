package com.example.tems.Tems.cbm;

import java.util.List;

/**
 * The questionnaire and quick survey CBM supplied, worded to fit a USSD screen (the whole screen, options included,
 * must stay near 140 characters). The service saves these once, the first time the app starts and a form with the
 * same code is missing. After that the database is the source: edit the wording there, and it is never overwritten.
 */
public final class CbmSurveyDefaults {
    private CbmSurveyDefaults() {}

    public record QuestionDef(String text, List<String> options) {}

    public record FormDef(String code, String title, String kind, int sortOrder, List<QuestionDef> questions) {}

    public static final List<FormDef> FORMS = List.of(
        new FormDef("QUESTIONNAIRE", "Questionnaire", "QUESTIONNAIRE", 1, List.of(
            new QuestionDef("Biggest economic challenge?",
                List.of("Cost of Living", "Unemployment", "Business Funding", "Accommodation", "Others")),
            new QuestionDef("Have you benefited from a government support programme?",
                List.of("Yes", "No", "Not Aware of Any")),
            new QuestionDef("What stops you accessing programmes?",
                List.of("No information", "Registration issues", "Eligibility rules", "Limited places", "Others")),
            new QuestionDef("Area needing urgent action?",
                List.of("Jobs and Empowerment", "Healthcare", "Education", "Food Security", "Infrastructure")),
            new QuestionDef("Most useful assistance?",
                List.of("Programme info", "Registration guide", "Skills development", "Access to services", "Others")),
            new QuestionDef("Receive info on government programmes?",
                List.of("Yes", "No")))),
        new FormDef("QUICK_SURVEY", "Quick Survey", "SURVEY", 2, List.of(
            new QuestionDef("How accessible are government services locally?",
                List.of("Very Accessible", "Accessible", "Fairly Accessible", "Not Accessible")),
            new QuestionDef("Rate public infrastructure locally?",
                List.of("Very Good", "Good", "Fair", "Poor")),
            new QuestionDef("Aware of empowerment programmes?",
                List.of("Fully Aware", "Partially Aware", "Not Aware")),
            new QuestionDef("Service needing urgent attention?",
                List.of("Employment", "Education", "Healthcare", "Food Security", "Infrastructure")),
            new QuestionDef("Preferred way to get public info?",
                List.of("SMS", "USSD", "Social Media", "Radio and TV", "Community Centres")))));
}
