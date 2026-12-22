# AI Text Classification API

Simple Spring Boot backend that classifies a piece of text into `Complaint`, `Query`, `Feedback`, or `Other` using Gemini and returns a confidence score.

Built with Java 25 and Spring Boot 4.2.1 (Maven).

## Project Layout

- `api/TagApi.java` - exposes `POST /api/classify` and checks input length/emptiness
- `core/MsgTagger.java` - calls Gemini `generateContent`, parses the reply, and handles fallback scoring
- `model/MsgInput.java` - request record (`text`)
- `model/TagResult.java` - response record (`category`, `confidence`)
- `errors/ApiErrorHandler.java` - maps bad JSON, missing keys, timeouts, and provider errors to JSON responses

## Setup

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

## Postman

Import `postman_collection.json` from the repo root to test all four categories and the blank-text validation check. The collection uses `baseUrl = http://localhost:8080`.