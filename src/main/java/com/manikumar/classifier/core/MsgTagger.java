package com.manikumar.classifier.core;

import com.manikumar.classifier.model.TagResult;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MsgTagger {

    private static final List<String> BUCKETS = List.of("Complaint", "Query", "Feedback", "Other");

    private static final Map<String, List<String>> CLUES = Map.of(
        "Complaint", List.of("broken", "damaged", "late", "refund", "worst", "error", "failed", "delay", "missing", "not working", "issue", "charge", "complaint"),
        "Query", List.of("how ", "what ", "when ", "where ", "why ", "can i", "could you", "status", "help", "?"),
        "Feedback", List.of("great", "good", "love", "fast", "smooth", "awesome", "nice", "thanks", "recommend", "helpful")
    );

    private static final String RULE_TEXT =
        "Classify the user message into one of: Complaint, Query, Feedback, Other. "
        + "Return only JSON with two fields: category (exact label) and confidence (number from 0 to 1). "
        + "Do not add markdown or extra text.";

    private final RestClient httpBot;
    private final JsonMapper jsonBox;
    private final String endpoint;
    private final String token;

    public MsgTagger(
            @Value("${ai.api.base-url}") String baseUrl,
            @Value("${ai.api.key:}") String token,
            @Value("${ai.api.model}") String modelId) {
        HttpClient rawClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
        JdkClientHttpRequestFactory reqSetup = new JdkClientHttpRequestFactory(rawClient);
        reqSetup.setReadTimeout(Duration.ofSeconds(20));

        String cleanBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

        this.httpBot = RestClient.builder().requestFactory(reqSetup).build();
        this.jsonBox = JsonMapper.builder().build();
        this.endpoint = cleanBase + "/" + modelId + ":generateContent";
        this.token = token;
    }

    public TagResult sortMessage(String userMsg) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "AI_API_KEY is missing");
        }

        GemPayload reqData = new GemPayload(
            new ReqBlock(List.of(new ReqPart(RULE_TEXT))),
            List.of(new ReqBlock(List.of(new ReqPart(userMsg)))),
            new GenCfg("application/json", new ThinkCfg("MINIMAL"))
        );

        GemReply reply = httpBot.post()
            .uri(endpoint)
            .header("x-goog-api-key", token)
            .contentType(MediaType.APPLICATION_JSON)
            .body(reqData)
            .retrieve()
            .body(GemReply.class);

        if (reply == null || reply.candidates() == null || reply.candidates().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "empty reply from ai provider");
        }

        ResContent resContent = reply.candidates().get(0).content();
        if (resContent == null || resContent.parts() == null || resContent.parts().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "blank reply from ai provider");
        }

        String modelLine = null;
        for (ResPart piece : resContent.parts()) {
            if (Boolean.TRUE.equals(piece.thought())) {
                continue;
            }
            if (piece.text() != null && !piece.text().isBlank()) {
                modelLine = piece.text();
                break;
            }
        }

        if (modelLine == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "no text returned by ai provider");
        }

        return unpackReply(modelLine, userMsg);
    }

    private TagResult unpackReply(String modelLine, String userMsg) {
        String cleaned = stripFence(modelLine);
        try {
            RawTag rawObj = jsonBox.readValue(cleaned, RawTag.class);
            if (rawObj == null) {
                return new TagResult("Other", 0.55);
            }
            String chosenBucket = pickBucket(rawObj.category());
            Double scoreNum = rawObj.confidence();
            boolean validScore = scoreNum != null
                && Double.isFinite(scoreNum)
                && scoreNum >= 0.0
                && scoreNum <= 1.0;

            double finalScore = validScore
                ? Math.round(scoreNum * 100.0) / 100.0
                : guessScore(chosenBucket, userMsg);

            return new TagResult(chosenBucket, finalScore);
        } catch (RuntimeException ex) {
            String lowReply = cleaned.toLowerCase(Locale.ROOT);
            String matched = "Other";
            for (String b : BUCKETS) {
                if (lowReply.contains(b.toLowerCase(Locale.ROOT))) {
                    matched = b;
                    break;
                }
            }
            return new TagResult(matched, guessScore(matched, userMsg));
        }
    }

    private String pickBucket(String rawName) {
        if (rawName == null) {
            return "Other";
        }
        String flat = rawName.trim().toLowerCase(Locale.ROOT);
        for (String b : BUCKETS) {
            if (b.toLowerCase(Locale.ROOT).equals(flat)) {
                return b;
            }
        }
        return "Other";
    }

    private double guessScore(String bucket, String userMsg) {
        if ("Other".equals(bucket)) {
            return 0.55;
        }
        List<String> hints = CLUES.getOrDefault(bucket, List.of());
        String lowText = userMsg.toLowerCase(Locale.ROOT);
        int hits = 0;
        for (String word : hints) {
            if (lowText.contains(word)) {
                hits++;
            }
        }
        if (hits >= 2) {
            return 0.85;
        }
        if (hits == 1) {
            return 0.75;
        }
        return 0.65;
    }

    private String stripFence(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("```")) {
            int nl = trimmed.indexOf('\n');
            trimmed = nl != -1 ? trimmed.substring(nl + 1) : trimmed.substring(3);
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private record ReqPart(String text) {}

    private record ReqBlock(List<ReqPart> parts) {}

    private record ThinkCfg(String thinkingLevel) {}

    private record GenCfg(String responseMimeType, ThinkCfg thinkingConfig) {}

    private record GemPayload(ReqBlock systemInstruction, List<ReqBlock> contents, GenCfg generationConfig) {}

    private record ResPart(String text, Boolean thought) {}

    private record ResContent(List<ResPart> parts) {}

    private record ResCandidate(ResContent content) {}

    private record GemReply(List<ResCandidate> candidates) {}

    private record RawTag(String category, Double confidence) {}
}