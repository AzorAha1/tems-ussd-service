# TEMS Election API for the CBM dashboard

Read-only endpoints for the election data the supervisors send by USSD (`*7447#`, menu 5 Elections).
Three lists match the three submenus: **Observations**, **Report Incident** and **Election Results**.
Plus a summary (the numbers for the dashboard tiles) and a meta call (the lists for the filter dropdowns).

Election data calls use `GET` and return JSON. Section 9 covers the separate SMS broadcast operations.

## 1. Base URL and key

Base URL: the TEMS service on Railway, then `/api/v1/cbm/election`

    https://<the-tems-railway-domain>/api/v1/cbm/election

Every call requires both server-only headers:

    X-API-Key: <the key>
    X-CBM-Geography: <short-lived signed area>

Configure the same independent random `CBM_DASHBOARD_GEO_SECRET` (at least 32 characters) on the dashboard and TEMS. Deploy both updates together. API-key-only clients will be denied. Keep both clocks synchronized. Never log the headers.

Next.js derives the area from the authenticated session and signs an HS256 JWT with audience `tems-cbm-geography`, issue time and a 60-second expiry. The `area` claim is `national` (no location), `state` (state name), or `lga` (state and LGA names). The token carries no account identity or role. TEMS trusts the signing server to assign geography.

TEMS applies mandatory names to submissions, counts and snapshots before querying. It resolves unique parent codes for register entries and restricts lookup choices. Conflicting geography is denied. Only national scope can read the global summary. Coordinators use filtered submission counts. Register dataset metadata and fixed filter definitions remain global.

- The key goes in the **header only**. A key in the web address is ignored.
- The key is a secret. Call this API **from the dashboard's server (backend)**, never from the browser,
  so the key does not end up in the page. The API has no CORS, so a browser on another domain will be blocked anyway.
- The key is set by the TEMS owner in Railway as `CBM_DASHBOARD_API_KEY` (32+ random characters) and sent to you privately.

| Result | Meaning |
|---|---|
| 200 | OK |
| 400 | A filter is wrong, e.g. `page=abc`. The `error` text says which. |
| 401 | `X-API-Key` missing or wrong |
| 403 | Missing, invalid or expired geography token, conflicting area, or national summary requested outside national scope |
| 503 | API key or geographic secret unavailable or misconfigured |
| 500 | The data could not be read. Try again; tell the TEMS owner if it keeps happening. |

Errors look like `{"error": "Missing or wrong X-API-Key."}`.
Responses are sent with `Cache-Control: no-store`, so do not cache them for longer than your own refresh.

## 2. The endpoints

| Dashboard section | Endpoint | USSD menu it comes from |
|---|---|---|
| Election Observation | `GET /observations` | Observations |
| Election Reports | `GET /reports` (also `/incidents`) | Report Incident |
| Election Results | `GET /results` | Election Results |
| Tiles / totals | `GET /summary` | all of the above |
| Filter dropdown values | `GET /meta` | all of the above |

### Filters (all optional, all combine)

Sent as query parameters, e.g. `/results?state=Abia&flagged=true&page=1&size=50`.
Text filters ignore upper/lower case and must match the whole value.

| Parameter | Works on | What it does |
|---|---|---|
| `page` | lists | Page number, **starts at 1** (default 1) |
| `size` | lists | Rows per page (default 50, maximum 200) |
| `reference` | lists | One record, e.g. `RES1002` |
| `state`, `lga`, `ward` | lists | Place, as the supervisor chose it, e.g. `state=Abia` |
| `puCode` | lists | Polling unit. `01/01/01/001` or `010101001` both work |
| `status` | lists | `NEW`, `FLAGGED` (results). See `/meta` |
| `from`, `to` | lists | Date or date-time the record was sent: `2026-12-08` or `2026-12-08T09:30:00`. A date alone as `to` means the whole day |
| `type` | observations, reports | The type name, e.g. `type=BVAS Fault` (URL-encode the space) |
| `electionType` | results | `PRESIDENTIAL`, `SENATORIAL`, `HOUSE_OF_REPS`, `GOVERNORSHIP`, `STATE_ASSEMBLY`, `OTHER` |
| `flagged` | results | `true` = only results with a check flag, `false` = only clean ones |
| `cancelled` | results | `true` / `false` |

Lists are **newest first**.
Every list answers with `page`, `size`, `total` (all matching rows), `pages` and `items`.

### Example calls

    curl -H "X-API-Key: $KEY" -H "X-CBM-Geography: $SCOPE" "https://<domain>/api/v1/cbm/election/observations?size=20"

    curl -H "X-API-Key: $KEY" -H "X-CBM-Geography: $SCOPE" --get "https://<domain>/api/v1/cbm/election/reports" \
         --data-urlencode "type=BVAS Fault" --data-urlencode "state=Abia"

    curl -H "X-API-Key: $KEY" -H "X-CBM-Geography: $SCOPE" "https://<domain>/api/v1/cbm/election/results?electionType=PRESIDENTIAL&flagged=true&from=2026-12-08&to=2026-12-09"

    curl -H "X-API-Key: $KEY" -H "X-CBM-Geography: $SCOPE" "https://<domain>/api/v1/cbm/election/summary"

To read everything, loop `page=1,2,3...` until `page > pages`.

## 3. Observations  `GET /observations`

What the supervisor sent from the Observations menu: a time or a note for each stage of the day.

Types: Arrival of Materials, Arrival of Electoral Officials, Commencement of Accreditation,
Commencement of Voting, Close of Voting, Other Observations.

```json
{
  "page": 1,
  "size": 50,
  "total": 6,
  "pages": 1,
  "items": [
    {
      "reference": "OBS1005",
      "observationType": "Close of Voting",
      "observationValue": "14:30",
      "puCode": "24/11/01/001",
      "state": "Lagos",
      "lga": "Ikeja",
      "ward": "Ward 3",
      "supervisorReference": "SUP1002",
      "supervisorName": "Test Two",
      "supervisorPhone": "0707****735",
      "memberCheck": "CONFIRMED",
      "status": "NEW",
      "createdAt": "2026-12-09T14:31:00"
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `reference` | Record number, unique |
| `observationType` | One of the types above |
| `observationValue` | What the supervisor typed (a time like `08:15`, or a note for Other Observations) |
| `puCode`, `state`, `lga`, `ward` | The polling unit and its place |
| `supervisorReference`, `supervisorName` | The polling unit supervisor who sent it |
| `supervisorPhone` | Phone, **masked** (see section 7) |
| `memberCheck` | `CONFIRMED` = CBM confirmed the supervisor's member ID when they registered; `NOT_CONFIRMED` = it could not be confirmed then (CBM checks it later); can be `null` |
| `status` | `NEW` |
| `createdAt` | When it was sent (see times, section 7) |

## 4. Reports  `GET /reports`

What the supervisor sent from the Report Incident menu.

Types: Violence/Threat, Ballot Snatching, No/Late Materials, BVAS Fault, IReV Fault, Other Incidents.

```json
{
  "page": 1,
  "size": 50,
  "total": 2,
  "pages": 1,
  "items": [
    {
      "reference": "INC1002",
      "incidentType": "Ballot Snatching",
      "description": "Men with guns",
      "puCode": "24/11/01/001",
      "state": "Lagos",
      "lga": "Ikeja",
      "ward": "Ward 3",
      "supervisorReference": "SUP1002",
      "supervisorName": "Test Two",
      "supervisorPhone": "0707****735",
      "memberCheck": "CONFIRMED",
      "status": "NEW",
      "createdAt": "2026-12-08T12:00:00"
    }
  ]
}
```

Fields are the same as Observations, except `incidentType` and `description` (the supervisor's own words)
replace `observationType` and `observationValue`.

## 5. Results  `GET /results`

The polling unit result a supervisor sent in real time from the Election Results menu.
This is the supervisor's own figure for their polling unit. There is no INEC / IReV comparison.

```json
{
  "page": 1,
  "size": 50,
  "total": 5,
  "pages": 1,
  "items": [
    {
      "reference": "RES1002",
      "electionType": "PRESIDENTIAL",
      "puCode": "01/01/01/001",
      "state": "Abia",
      "lga": "Aba North",
      "ward": "Ward 1",
      "supervisorReference": "SUP1001",
      "supervisorName": "Test One",
      "supervisorPhone": "0805****343",
      "memberCheck": "CONFIRMED",
      "source": "USSD",
      "cancelled": false,
      "registeredVoters": 500,
      "accreditedVoters": 300,
      "votesCast": 290,
      "validVotes": 285,
      "rejectedVotes": 10,
      "partyVotes": [
        {
          "party": "APC",
          "votes": 150
        },
        {
          "party": "ADC",
          "votes": 100
        },
        {
          "party": "PDP",
          "votes": 30
        }
      ],
      "otherPartiesVotes": 0,
      "flagged": true,
      "flags": [
        "VALID+REJECTED!=CAST",
        "PARTIES!=VALID"
      ],
      "status": "FLAGGED",
      "createdAt": "2026-12-08T13:30:00"
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `electionType` | `PRESIDENTIAL`, `SENATORIAL`, `HOUSE_OF_REPS`, `GOVERNORSHIP`, `STATE_ASSEMBLY`, `OTHER` |
| `source` | How it arrived (`USSD`) |
| `cancelled` | `true` when the election at that unit was cancelled |
| `registeredVoters`, `accreditedVoters`, `votesCast`, `validVotes`, `rejectedVotes` | The counts the supervisor entered (`null` if not given, e.g. when cancelled) |
| `partyVotes` | List of `{party, votes}`, in the order entered |
| `otherPartiesVotes` | Votes for all other parties together |
| `flagged` | `true` when a check below failed |
| `flags` | Which checks failed (see below) |
| `status` | `NEW` or `FLAGGED` |

The two checks are done automatically when the result is sent. A flagged result is **still saved and returned**; the flag is a warning to look at it, not a rejection.

| Flag | Meaning |
|---|---|
| `VALID+REJECTED!=CAST` | Valid votes plus rejected votes do not equal the votes cast |
| `PARTIES!=VALID` | The party votes plus the other parties do not equal the valid votes |

Each supervisor phone can send **one result per election type**; a second try on USSD is refused.
Different supervisors can report the same polling unit, so the same `puCode` and `electionType` can appear on
more than one row. Each is its own row: tell them apart with `supervisorReference` and `createdAt`.

## 6. Summary and meta

`GET /summary` is for the tiles. Counts only, no personal data.

```json
{
  "supervisors": {
    "total": 4,
    "byStatus": {
      "AUTHORISED": 2,
      "PENDING": 1,
      "REJECTED": 1
    }
  },
  "results": {
    "total": 5,
    "flagged": 2,
    "cancelled": 1,
    "pollingUnitsReporting": 2,
    "byElectionType": {
      "GOVERNORSHIP": {
        "total": 1,
        "flagged": 0,
        "cancelled": 1
      },
      "HOUSE_OF_REPS": {
        "total": 1,
        "flagged": 1,
        "cancelled": 0
      },
      "PRESIDENTIAL": {
        "total": 3,
        "flagged": 1,
        "cancelled": 0
      }
    }
  },
  "observations": {
    "total": 6,
    "byType": {
      "Arrival of Electoral Officials": 1,
      "Arrival of Materials": 1,
      "Close of Voting": 1,
      "Commencement of Accreditation": 1,
      "Commencement of Voting": 1,
      "Other Observations": 1
    }
  },
  "reports": {
    "total": 2,
    "byType": {
      "BVAS Fault": 1,
      "Ballot Snatching": 1
    }
  }
}
```

`pollingUnitsReporting` is the number of different polling units that have sent at least one result.

`GET /meta` gives the fixed lists for the filter dropdowns (the same lists the USSD menus offer):
`observationTypes`, `reportTypes`, `electionTypes` (`code` and `name`), `supervisorStatuses`,
`resultStatuses` and `resultFlags` (code and meaning).

```json
{
  "observationTypes": [
    "Arrival of Materials",
    "Arrival of Electoral Officials",
    "Commencement of Accreditation",
    "Commencement of Voting",
    "Close of Voting",
    "Other Observations"
  ],
  "reportTypes": [
    "Violence/Threat",
    "Ballot Snatching",
    "No/Late Materials",
    "BVAS Fault",
    "IReV Fault",
    "Other Incidents"
  ],
  "electionTypes": [
    {
      "code": "PRESIDENTIAL",
      "name": "Presidential Election"
    },
    {
      "code": "SENATORIAL",
      "name": "Senatorial Election"
    },
    {
      "code": "HOUSE_OF_REPS",
      "name": "House of Representatives"
    },
    {
      "code": "GOVERNORSHIP",
      "name": "Governorship Election"
    },
    {
      "code": "STATE_ASSEMBLY",
      "name": "State House of Assembly"
    },
    {
      "code": "OTHER",
      "name": "Other Elections"
    }
  ],
  "supervisorStatuses": [
    "PENDING",
    "AUTHORISED",
    "REJECTED"
  ],
  "resultStatuses": [
    "NEW",
    "FLAGGED"
  ],
  "resultFlags": [
    {
      "code": "VALID+REJECTED!=CAST",
      "meaning": "Valid votes plus rejected votes do not equal the votes cast."
    },
    {
      "code": "PARTIES!=VALID",
      "meaning": "The party votes plus the other parties do not equal the valid votes."
    }
  ]
}
```

## 7. Good to know

- **Phone numbers are masked** (`0805****343`) unless the TEMS owner switches on `CBM_DASHBOARD_SHOW_PHONE=true`.
  Use `supervisorReference` to tell supervisors apart.
- **Times** (`createdAt`) are the server's own clock, written like `2026-12-08T13:30:00`, with no time-zone sign.
  The `from` / `to` filters use the same clock. Railway servers normally run on UTC, which is 1 hour behind Nigeria,
  so the TEMS owner must confirm which clock the server uses before the dashboard shows these as local times.
- A missing value comes as `null`. Lists with nothing in them come as `[]`.
- Text such as `&` and apostrophes is returned as the supervisor typed it.
- **Sample data:** the JSON above is made-up test data. Real rows have exactly the same shape.
- The key is checked on every call and wrong keys are logged (with the caller's address, never the key).
  If the key leaks, tell the TEMS owner to change `CBM_DASHBOARD_API_KEY` in Railway and redeploy.

## 8. Phase 3 read-only extensions

These endpoints require the updated TEMS deployment. They use the same base URL, required headers, masked-phone setting and `Cache-Control: no-store` behavior as the endpoints above. They do not change USSD data. A dashboard connected to an older deployment must show the extension as unavailable rather than inventing data.

### Hierarchical geography

- `GET /geography/states`
- `GET /geography/lgas?stateCode=01`
- `GET /geography/wards?stateCode=01&lgaCode=01`

Codes must be two-digit strings (preserve leading zeros); the parent codes are required for LGAs/wards. Each response has `dataset` and `items`. Items are `{code, name, filterValue}`. `filterValue` is the USSD-compatible canonical state name or cleaned LGA/ward name to pass to the existing `state`, `lga` or `ward` submission filter. Do not send a code to a name filter. Historical names not present in the lookup can still be used as exact text filters.

`dataset` contains `source`, `version`, `totalPollingUnits`, `complete` and `status` (`EMPTY`, `UNVERIFIED`, `VERIFIED`). Default metadata is unverified. The TEMS owner may set `CBM_DASHBOARD_GEOGRAPHY_SOURCE`, `CBM_DASHBOARD_GEOGRAPHY_VERSION`, and `CBM_DASHBOARD_GEOGRAPHY_VERIFIED=true` after verifying the register's import/completeness. A blank/default version or empty register never yields `complete=true`. This setting is an operator assertion, not independent verification by the API.

### Polling-unit register

`GET /polling-units` returns the usual `page`, `size`, `total`, `pages`, `items` envelope plus `dataset`.

Filters: optional `stateCode`, `lgaCode`, `wardCode` (two digits), exact names `state`, `lga`, `ward`, `puCode`, and list `page`/`size`. Filters combine. Each item contains `puCode`, `name`, `state`, `stateCode`, `lga`, `lgaCode`, `ward`, `wardCode`. This is the master register, not a list of submissions. Do not treat an empty/unverified register as zero reporting coverage.

### Grouped submission counts

`GET /submission-counts?resource=results&groupBy=state`

`resource` is `results` (default), `observations` or `reports`. `groupBy` is `state` (default), `lga` or `ward`. Applicable list filters combine; pagination does not limit aggregates. The response contains `resource`, `groupBy`, `total` (matching submitted records), `groups`, `retrievedAt` (UTC), and a scope description.

Each group includes the grouping place and its parent names, plus `submitted`, `flagged`, `cancelled`, and `pollingUnitsReporting` (distinct unit codes in that group). Null/unknown geography remains visible. Counts include flagged/cancelled submissions unless filtered. Multiple supervisors count as separate submitted records. Reporting-unit counts are distinct within each group and must not be blindly summed across conflicting labels. At most 2,000 groups are returned; larger queries return 413 and need narrower filters.

These counts support a submission-activity map. They are not collated votes, party leads or official results.

### Bounded consistent snapshot

`GET /snapshot?resource=results&state=Abia`

The resource and applicable list filters select records. Display `page`/`size` are ignored; the limit is 2,000 selected records. All rows are fetched by **one SELECT** using the same newest-first ordering and JSON field/masking rules as the lists. PostgreSQL provides one consistent view for that read. See [PostgreSQL transaction isolation](https://www.postgresql.org/docs/current/transaction-iso.html).

If more than 2,000 records match, the API returns 413 (`{"error":"Snapshot exceeds 2,000 records. Narrow the filters."}`) instead of truncating. The service uses a read-only repeatable-read transaction, with a 15-second JDBC query timeout and 30-second transaction timeout.

The response is:

```text
{
  resource,
  consistency: "single-statement-snapshot",
  snapshotId,
  startedAt, completedAt,
  total, limit: 2000,
  items: [the normal resource records]
}
```

`startedAt`/`completedAt` are a UTC observation interval, not an exact database snapshot timestamp. `snapshotId` labels this returned response; it is not a credential, resumable token or stored export job. Later requests may see later data. The dashboard may create immutable CSV/JSON files from the returned rows while preserving the snapshot provenance.

The existing `source` field is opaque: current persistence can return `SUPERVISOR`, while the earlier examples use `USSD`. Preserve the returned value instead of rejecting other source strings.

## 9. Supervisor SMS broadcasts

The three POST operations under `/api/v1/cbm/election/sms` are separate from the read-only election endpoints. They require the usual API key and signed geographic scope plus `X-CBM-Broadcast-Key` matching `CBM_SMS_BROADCAST_KEY` (32+ characters). The dashboard authenticates the operator, authorizes broadcast access and supplies the Better Auth user ID in `actor`. Only the dashboard server should hold these credentials.

- `POST /sms/preview` accepts `actor`, `state`, optional `lga` and `ward`, and `message`. A ward requires an LGA. It selects AUTHORISED supervisors using exact case-insensitive location names and deduplicates normalized phone numbers. It returns the review ID, message, area and count. No phone numbers are returned.
- `POST /sms/send` accepts `actor`, reviewed `id` and `state`. It locks the draft and queues the immutable message once. Repeating the same confirmation cannot enqueue it twice. A changed recipient list, invalid draft or expired review returns 409. Review a new draft before proceeding.
- `POST /sms/history` accepts `actor` and returns up to ten confirmed broadcasts in the operator's current scope with UTC epoch milliseconds and aggregated outcomes.

Install [db/cbm-sms.sql](db/cbm-sms.sql) before enabling the key. The scheduled worker claims up to 25 pending rows per pass and sends through SmsServiceClient to `tems-sms-service` at `POST /api/sms/send`. A changed number, revoked status or move outside the area skips that recipient. Confirmed jobs survive restarts. Pending jobs resume when the worker is enabled. A claim interrupted for three minutes becomes unknown and is never automatically replayed. Submitted indicates service acceptance. Confirm handset delivery separately. Expired unconfirmed drafts are removed by the worker. Confirmed records remain until removed by the operator's retention process.
