# AI Text Classification API

A Spring Boot REST microservice that classifies customer messages into **`Complaint`**, **`Query`**, **`Feedback`**, or **`Other`** using Google Gemini, returning the predicted category and a normalized confidence score (`0.0` to `1.0`). Includes a lightweight built-in web UI for interactive testing, structured error handling, a Postman collection, and a GitHub Actions Buildpacks pipeline for Render deployment.

**Stack:** Java 25 | Spring Boot 4.2.1 | Maven Wrapper | Spring `RestClient` | Google Gemini API | GitHub Actions + GHCR | Render

---

## Assignment Requirements Coverage

| Requirement | Implementation |
| :--- | :--- |
| Single `POST` REST endpoint accepting text | `POST /api/classify` (`TagApi.java`) accepting `{"text": "..."}` |
| AI-based classification | Calls Gemini `generateContent` (`MsgTagger.java`) using a strict system instruction and JSON response mode |
| Returns `category` and `confidence` (with fallback) | Validates allowed labels and `0.0..1.0` range; applies keyword-based fallback scoring if the model omits or returns an invalid score |
| Modular controller / service / model structure | Separated into `api/`, `core/`, `model/`, and `errors/` packages |
| Error handling | Global `@RestControllerAdvice` (`ApiErrorHandler.java`) returning consistent `{"error": "..."}` JSON with proper HTTP status codes |
| Environment variable secret management | `AI_API_KEY`, `AI_MODEL`, `AI_API_BASE_URL`, and `PORT` injected at runtime; no secrets committed |
| Documentation & testing artifacts | This `README.md`, `postman_collection.json`, and an interactive browser UI served at `/` |

---

## Architecture & Request Flow

```text
Client (Web UI / Postman / curl)
        |
        v  POST /api/classify  {"text": "..."}
   TagApi.java        (validates Content-Type, non-blank input, max 5000 chars)
        |
        v
  MsgTagger.java      (builds Gemini payload -> 10s connect / 35s read timeout
        |              -> 1 retry on 502/503/504 -> defensive JSON parsing
        |              -> fallback confidence scoring when needed)
        v
   TagResult          {"category": "...", "confidence": 0.99}

Any validation, routing, timeout, or upstream error
        |
        v
ApiErrorHandler.java  -> consistent JSON {"error": "..."} + accurate HTTP status
```

### Project Layout

```text
├── .github/workflows/deploy-image.yml   # Buildpacks CI/CD pipeline -> pushes image to GHCR
├── src/main/java/com/manikumar/classifier/
│   ├── AiTextClassificationApiApplication.java
│   ├── api/TagApi.java                  # POST /api/classify controller & input validation
│   ├── core/MsgTagger.java              # Gemini RestClient call, retry, parser & fallback scoring
│   ├── errors/ApiErrorHandler.java      # Global exception handler with typed ErrMsg record
│   └── model/
│       ├── MsgInput.java                # Request record (text)
│       └── TagResult.java               # Response record (category, confidence)
├── src/main/resources/
│   ├── application.properties           # Externalized env var bindings & dynamic PORT
│   └── static/
│       ├── index.html                   # Interactive test UI (sample chips, validation, confidence bar)
│       └── style.css                    # Minimal responsive styling
├── postman_collection.json              # Ready-to-import 5-request Postman suite
└── pom.xml                              # Java 25 & Spring Boot 4.2.1 build config
```

---

## Quick Start (Local Setup)

**Prerequisites:** Java 25. Maven Wrapper (`mvnw` / `mvnw.cmd`) is included, so no separate Maven installation is needed.

### Environment Variables

Read from `src/main/resources/application.properties`:

| Variable | Required | Default | Description |
| :--- | :---: | :--- | :--- |
| `AI_API_KEY` | Yes | *(empty)* | Gemini API key from Google AI Studio |
| `AI_MODEL` | No | `gemini-helium` | Model name (optional `models/` prefix is stripped automatically) |
| `AI_API_BASE_URL` | No | `https://generativelanguage.googleapis.com/v1beta/models` | Base endpoint URL (trailing `/` trimmed automatically) |
| `PORT` | No | `8080` | HTTP server port (automatically injected by Render) |

### Run on Windows (PowerShell)

```powershell
$env:AI_API_KEY = "your_api_key"
.\mvnw.cmd spring-boot:run
```

### Run on Linux / macOS

```bash
export AI_API_KEY="your_api_key"
./mvnw spring-boot:run
```

Once running, the server listens on `http://localhost:8080`.

---

## API Reference

### `POST /api/classify`

- **Headers:** `Content-Type: application/json`
- **Request Body:**

```json
{
  "text": "My order arrived two weeks late and the box was damaged."
}
```

- **Response (`200 OK`):**

```json
{
  "category": "Complaint",
  "confidence": 0.99
}
```

### Quick Test Commands

**curl (Linux / macOS / Git Bash):**

```bash
curl -X POST http://localhost:8080/api/classify \
  -H "Content-Type: application/json" \
  -d '{"text":"My order arrived two weeks late and the box was damaged."}'
```

**PowerShell (Windows):**

```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/classify" `
  -Method Post `
  -ContentType "application/json" `
  -Body '{"text":"My order arrived two weeks late and the box was damaged."}'
```

### Error Responses

All errors return a typed JSON record: `{"error": "<message>"}`.

| HTTP Status | Trigger | Response Message |
| :---: | :--- | :--- |
| `400` | Blank or missing `text` | `text cannot be empty` |
| `400` | Input exceeds 5,000 characters | `text is too long (max 5000 chars)` |
| `400` | Malformed or missing JSON body | `invalid or missing json body` |
| `401` | Invalid or unactivated `AI_API_KEY` | `invalid or unactivated api key` |
| `404` | Unknown endpoint path | `endpoint not found` |
| `405` | Unsupported HTTP method (e.g., `GET /api/classify`) | `method not allowed` |
| `415` | Non-JSON `Content-Type` header | `content type must be application/json` |
| `429` | Upstream Gemini rate limit hit | `ai provider rate limit hit` |
| `500` | Missing `AI_API_KEY`, `AI_MODEL`, or `AI_API_BASE_URL` | `<VAR_NAME> is missing` |
| `500` | Unexpected unhandled server error | `something went wrong` |
| `502` | Upstream `403`, non-retryable/exhausted `5xx`, network error, or blank AI payload | `api key rejected or missing permission` / `ai provider returned <code>` / `could not reach ai provider` |
| `504` | Upstream timeout (`HttpTimeoutException` anywhere in cause chain) | `ai provider timed out` |

---

## How AI & Fallback Logic Work

1. **Prompt & Payload:** `MsgTagger` sends the cleaned message to Gemini's `:generateContent` endpoint over Spring `RestClient` with the `x-goog-api-key` header (keeping the key out of URLs and logs). A system instruction constrains the output strictly to JSON with `category` and `confidence` (`0` to `1`), alongside `responseMimeType: "application/json"` and `thinkingLevel: "MINIMAL"`.
2. **Timeouts & Retry:** Java's `HttpClient` enforces a `10s` connect timeout and a `35s` read timeout. Transient upstream `502`, `503`, or `504` errors trigger **one automatic retry** after a `500ms` pause before surfacing a clean `502` error.
3. **Defensive Parsing:** Internal `thought` parts are skipped, remaining text parts are concatenated, markdown code fences (if emitted) are stripped, and only the `{...}` JSON slice is parsed. The `confidence` field is accepted as either a JSON number or a numeric string and rounded to two decimal places.
4. **Fallback Confidence Mapping:** If the model omits `confidence`, returns a value outside `0..1` (or non-finite/non-numeric), or replies in plain text instead of valid JSON, `MsgTagger` still recovers a valid category (defaulting to `Other` if unrecognized) and computes a deterministic score from category keyword matches in the input:

| Condition | Fallback Confidence |
| :--- | :---: |
| Category is `Other` | `0.55` |
| `0` keyword hits in input text | `0.65` |
| `1` keyword hit in input text | `0.75` |
| `2+` keyword hits in input text | `0.85` |

---

## Built-in Web UI

Opening `http://localhost:8080` serves a minimal HTML/CSS interface (`src/main/resources/static/`) wired directly to `POST /api/classify`:

- One-click sample chips for `Complaint`, `Query`, `Feedback`, and `Other`
- Live `0 / 5000` character counter and `Ctrl + Enter` submit shortcut
- Color-coded category badge and animated confidence progress bar
- `45s` `AbortController` timeout and clear inline alerts for `504`, `429`, `401`, and validation errors

---

## Verification Summary

Verified locally via PowerShell and Postman against `http://localhost:8080`:

| Test Case | Expected | Observed Result |
| :--- | :---: | :--- |
| Valid `Complaint`, `Query`, `Feedback`, `Other` inputs | `200` | Returned matching labels with `0.95`–`0.99` confidence |
| Casual greeting (`"hello i am mani what are u doing"`) | `200` | `{"category":"Other","confidence":0.95}` (semantic match, not keyword-tricked) |
| Blank text (`{"text":"   "}`) | `400` | `{"error":"text cannot be empty"}` |
| Wrong content type (`text/plain`) | `415` | `{"error":"content type must be application/json"}` |
| Wrong HTTP method (`GET /api/classify`) | `405` | `{"error":"method not allowed"}` |
| Unknown route (`GET /api/wrong`) | `404` | `{"error":"endpoint not found"}` |
| Upstream Gemini `503` spike | `502` | Retried once and returned `{"error":"ai provider returned 503"}` |

### Postman Collection

Import `postman_collection.json` from the repository root to run all 5 preconfigured requests (`Classify Complaint`, `Classify Query`, `Classify Feedback`, `Classify Other`, and `Validation Error (Empty Text)`). The collection uses `baseUrl = http://localhost:8080`—swap `baseUrl` to test a deployed instance.

---

## Deployment (GitHub Actions + Render)

No `Dockerfile` is required. Pushing to `main` (or running `workflow_dispatch`) triggers `.github/workflows/deploy-image.yml`, which builds an OCI image via Spring Boot Buildpacks (`./mvnw -B -DskipTests spring-boot:build-image`) and pushes it to GitHub Container Registry:

```text
ghcr.io/man-kumar/ai-text-classification-api:latest
```

1. **Make the image public:** GitHub **Packages** -> `ai-text-classification-api` -> **Package settings** -> **Change visibility** -> **Public**.
2. **Create Render service:** **New +** -> **Web Service** -> **Existing Image** -> enter `ghcr.io/man-kumar/ai-text-classification-api:latest`.
3. **Configure environment variables** (Render injects `PORT` automatically; the JVM flags fit Paketo's memory calculator into Render's 512 MB Free tier):
   - `AI_API_KEY` = your active Gemini API key
   - `BPL_JVM_THREAD_COUNT` = `40`
   - `BPL_JVM_HEAD_ROOM` = `10`
   - `JAVA_TOOL_OPTIONS` = `-XX:ReservedCodeCacheSize=64M -XX:MaxMetaspaceSize=128M -XX:MaxDirectMemorySize=10M`
4. **Deploy:** After subsequent pushes to `main` rebuild the image, trigger **Manual Deploy -> Deploy latest image** in Render. Free-tier instances sleep when idle, so the first request after inactivity typically takes ~30–60 seconds to wake up.

---

## Security & Design Notes

- **Secret Hygiene:** `AI_API_KEY` is never hardcoded, never passed in query strings, and never logged; SLF4J warnings/errors log only status codes and safe failure descriptions.
- **Input Safety:** Request bodies are strictly size-capped (`5000` chars) and whitespace-trimmed; the frontend renders server strings via `textContent` rather than `innerHTML`.
- **Resilience vs. Honest Failure:** Transient `502`/`503`/`504` responses retry once automatically; if the AI provider remains unavailable or times out, the API returns an accurate `502`/`504` error instead of silently guessing a classification.
- **Scope:** Intentionally kept stateless with no database or auth layer to match the assignment specification.
