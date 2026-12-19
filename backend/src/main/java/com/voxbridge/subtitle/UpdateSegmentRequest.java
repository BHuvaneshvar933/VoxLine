package com.voxbridge.subtitle;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateSegmentRequest(
        @NotBlank(message = "translatedText must not be blank")
        @Size(max = 2000, message = "translatedText must not exceed 2000 characters")
        String translatedText
) {
}
