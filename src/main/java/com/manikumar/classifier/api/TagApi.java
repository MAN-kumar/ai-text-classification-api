package com.manikumar.classifier.api;

import com.manikumar.classifier.core.MsgTagger;
import com.manikumar.classifier.model.MsgInput;
import com.manikumar.classifier.model.TagResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class TagApi {

    private static final int MAX_LENGTH = 5000;

    private final MsgTagger tagger;

    public TagApi(MsgTagger tagger) {
        this.tagger = tagger;
    }

    @PostMapping(
        value = "/classify",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<TagResult> checkText(@RequestBody MsgInput incoming) {
        if (incoming == null || incoming.text() == null || incoming.text().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "text cannot be empty");
        }

        String cleaned = incoming.text().strip();
        if (cleaned.length() > MAX_LENGTH) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "text is too long (max " + MAX_LENGTH + " chars)"
            );
        }

        return ResponseEntity.ok(tagger.sortMessage(cleaned));
    }
}