package com.manikumar.classifier.api;

import com.manikumar.classifier.core.MsgTagger;
import com.manikumar.classifier.model.MsgInput;
import com.manikumar.classifier.model.TagResult;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class TagApi {

    private final MsgTagger tagger;

    public TagApi(MsgTagger tagger) {
        this.tagger = tagger;
    }

    @PostMapping("/classify")
    public ResponseEntity<?> checkText(@RequestBody MsgInput incoming) {
        if (incoming == null || incoming.text() == null || incoming.text().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "text cannot be empty"));
        }

        String cleaned = incoming.text().trim();
        if (cleaned.length() > 5000) {
            return ResponseEntity.badRequest().body(Map.of("error", "text is too long (max 5000 chars)"));
        }

        TagResult verdict = tagger.sortMessage(cleaned);
        return ResponseEntity.ok(verdict);
    }
}