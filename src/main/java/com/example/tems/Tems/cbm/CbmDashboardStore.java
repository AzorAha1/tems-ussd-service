package com.example.tems.Tems.cbm;

import java.util.Map;

/**
 * What the dashboard endpoints read. The real implementation runs SELECT statements on the database
 * (CbmDashboardService); a test can use a simple fake. Each method gets the request parameters exactly as the caller
 * sent them and returns the JSON to send back.
 */
public interface CbmDashboardStore {
    Map<String, Object> observations(Map<String, String> request, boolean showPhone);

    Map<String, Object> reports(Map<String, String> request, boolean showPhone);

    Map<String, Object> results(Map<String, String> request, boolean showPhone);

    Map<String, Object> summary();
}
