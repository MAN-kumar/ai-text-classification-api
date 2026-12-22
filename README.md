# AI Text Classification API

Simple Spring Boot backend (with a small web page for testing) that classifies a piece of text into `Complaint`, `Query`, `Feedback`, or `Other` using Gemini and returns a confidence score.

Built with Java 25 and Spring Boot 4.2.1 (Maven).

## Project Layout

- `src/main/java/com/manikumar/classifier/api/TagApi.java` - exposes `POST /api/classify` and checks input length/emptiness
- `src/main/java/com/manikumar/classifier/core/MsgTagger.java` - calls Gemini `generateContent`, parses the reply, and handles fallback scoring
- `src/main/java/com/manikumar/classifier/model/MsgInput.java` - request record (`text`)
- `src/main/java/com/manikumar/classifier/model/TagResult.java` - response record (`category`, `confidence`)
- `src/main/java/com/manikumar/classifier/errors/ApiErrorHandler.java` - maps bad JSON, missing keys, timeouts, and provider errors to JSON responses
- `src/main/resources/static/` - basic HTML/CSS frontend (`index.html`, `style.css`) served at `/`
- `.github/workflows/deploy-image.yml` - builds and pushes the container image to GHCR using Spring Boot Buildpacks
- `postman_collection.json` - sample requests for Postman

## Local Setup

Requirements: Java 25 (Maven wrapper is included, so no separate Maven install is needed).

Environment variables (read in `src/main/resources/application.properties`):

- `AI_API_KEY` (required) - Gemini API key from Google AI Studio
- `AI_MODEL` (optional, default: `gemini-helium`)
- `AI_API_BASE_URL` (optional, default: `https://generativelanguage.googleapis.com/v1beta/models`)
- `PORT` (optional, default: `8080`)

Run on Windows (PowerShell):

```powershell
$env:AI_API_KEY = "your_api_key"
.\mvnw.cmd spring-boot:run
```

Run on Linux/macOS:

```bash
export AI_API_KEY="your_api_key"
./mvnw spring-boot:run
```

## Web UI

Once the server is running, open `http://localhost:8080` in a browser. The page talks directly to `POST /api/classify` and includes:

- Quick sample buttons for `Complaint`, `Query`, `Feedback`, and `Other`
- A 5000-character counter and `Ctrl + Enter` submit shortcut
- Category badge and confidence bar for valid responses
- Inline error messages for validation or upstream failures

## API Usage

Endpoint: `POST http://localhost:8080/api/classify`  
Header: `Content-Type: application/json`

Request:

```json
{
  "text": "My order arrived two weeks late and the box was damaged."
}
```

Response (`200 OK`):

```json
{
  "category": "Complaint",
  "confidence": 0.99
}
```

Error responses:
- Empty or blank `text` returns `400` with `{"error":"text cannot be empty"}`
- Text over 5000 characters returns `400` with `{"error":"text is too long (max 5000 chars)"}`
- Broken/missing JSON body returns `400` with `{"error":"invalid or missing json body"}`
- Missing `AI_API_KEY` returns `500`, invalid/unactivated key returns `401`, rate limit returns `429`, and upstream timeouts/failures return `504`/`502`

## How AI Is Used

When a request arrives, `MsgTagger` sends the text to the Gemini `generateContent` endpoint using Java's HTTP client via Spring `RestClient` and the `x-goog-api-key` header. A system instruction asks the model (`gemini-helium` by default, with `thinkingLevel` set to `MINIMAL` and `responseMimeType` set to `application/json`) to pick one of `Complaint`, `Query`, `Feedback`, or `Other` and return JSON with `category` and `confidence` (0 to 1).

Thought parts (if included in the response) are skipped, and any stray markdown code fences are stripped before parsing. If the model skips `confidence`, gives a value outside `0..1`, or replies in plain text instead of valid JSON, the service maps a fallback score based on simple keyword matches in the input (`0.55` for `Other`, `0.65` for 0 matches, `0.75` for 1 match, and `0.85` for 2 or more matches).

## Deployment (GitHub Actions + Render)

No `Dockerfile` is used. Pushing to `main` (or running the workflow manually from the Actions tab) triggers `.github/workflows/deploy-image.yml`, which builds the app with Spring Boot Buildpacks (`./mvnw -B -DskipTests spring-boot:build-image`) and pushes the image to GitHub Container Registry:

`ghcr.io/man-kumar/ai-text-classification-api:latest`

Before deploying on Render, open the package under GitHub **Packages** -> **Package settings** -> **Change visibility** and set it to **Public**.

On Render (**New +** -> **Web Service** -> **Existing Image**):

1. Use Image URL: `ghcr.io/man-kumar/ai-text-classification-api:latest`
2. Add these environment variables (the `BPL_*` and `JAVA_TOOL_OPTIONS` values keep Paketo's JVM memory calculation inside Render's 512 MB Free tier; `PORT` is injected automatically by Render):
   - `AI_API_KEY` = your Gemini API key
   - `BPL_JVM_THREAD_COUNT` = `40`
   - `BPL_JVM_HEAD_ROOM` = `10`
   - `JAVA_TOOL_OPTIONS` = `-XX:ReservedCodeCacheSize=64M -XX:MaxMetaspaceSize=128M -XX:MaxDirectMemorySize=10M`
3. Click **Deploy Web Service**.

Render Free services typically sleep when idle, so the first request after a break may take ~30-60 seconds to wake up. After future pushes to `main` rebuild the image, use **Manual Deploy -> Deploy latest image** in Render to pull the update.

## Postman

Import `postman_collection.json` from the repo root to test all four categories and the blank-text validation check. The collection uses `baseUrl = http://localhost:8080` (swap it for your Render URL to test the deployed service).