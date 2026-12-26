package am.mghon._43.questionnaire;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

final class QuestionnaireEditorForms {
    private static final String REQUIRED = "{editor.questionnaire.validation.required}";
    private static final String KEY = "{editor.questionnaire.validation.key}";
    private static final String NONNEGATIVE = "{editor.questionnaire.validation.nonnegativeWeight}";
    private static final String RANGE = "{editor.questionnaire.validation.weightRange}";

    private QuestionnaireEditorForms() {
    }

    static String revision(Object... fields) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object field : fields) {
                String value = String.valueOf(field);
                digest.update((value.length() + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(value.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    record Question(@NotBlank(message = REQUIRED) @Size(max = 100, message = KEY) String key,
                    @NotNull(message = REQUIRED) QuestionnaireQuestion.Category category,
                    @NotNull(message = REQUIRED) QuestionnaireAnswerType answerType,
                    @NotNull(message = REQUIRED) @PositiveOrZero(message = REQUIRED) Integer order,
                    Boolean active, Boolean required,
                    @NotBlank(message = REQUIRED) String hy, @NotBlank(message = REQUIRED) String en,
                    @NotBlank(message = REQUIRED) String ru, String revision) {
        Question {
            active = Boolean.TRUE.equals(active);
            required = Boolean.TRUE.equals(required);
        }
    }

    record Option(@NotBlank(message = REQUIRED) @Size(max = 100, message = KEY) String key,
                  @NotNull(message = REQUIRED) @PositiveOrZero(message = REQUIRED) Integer order,
                  Boolean active,
                  @NotBlank(message = REQUIRED) String hy, @NotBlank(message = REQUIRED) String en,
                  @NotBlank(message = REQUIRED) String ru, String target, String revision) {
        Option {
            active = Boolean.TRUE.equals(active);
            target = target == null ? "" : target.strip();
        }
    }

    record Mapping(@NotNull(message = REQUIRED) UUID tagId,
                   @PositiveOrZero(message = NONNEGATIVE) @Digits(integer = 131072, fraction = 16383, message = RANGE)
                   BigDecimal weight, Boolean remove, String revision) {
        Mapping {
            remove = Boolean.TRUE.equals(remove);
        }
    }

    record Weight(@NotNull(message = REQUIRED)
                  @PositiveOrZero(message = NONNEGATIVE) @Digits(integer = 131072, fraction = 16383, message = RANGE)
                  BigDecimal weight, String revision) {
    }

    record Reopen(@NotBlank(message = "{editor.delete.stale}") String revision) {
    }
}
