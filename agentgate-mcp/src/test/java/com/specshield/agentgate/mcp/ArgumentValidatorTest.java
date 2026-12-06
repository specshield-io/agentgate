package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ArgumentValidatorTest {

    private final ArgumentValidator create =
            new ArgumentValidator(ToolSchemas.CREATE_INPUT, JsonMapper.builder().build());

    private static Map<String, Object> valid() {
        Map<String, Object> args = new HashMap<>();
        args.put("title", "Kitchen sink draining slowly");
        args.put("description", "Synthetic.");
        args.put("priority", "LOW");
        args.put("site_address", "1 Example Way");
        args.put("idempotency_key", "key-12345678");
        return args;
    }

    @Test
    @DisplayName("valid arguments pass")
    void valid_() {
        assertThatCode(() -> create.validate(valid())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("missing, unknown, too long, wrong enum and bad pattern each fail as validation, naming the field")
    void invalid() {
        Map<String, Object> missing = valid();
        missing.remove("title");
        assertFails(missing, "title");
        Map<String, Object> unknown = valid();
        unknown.put("approve", true);
        assertFails(unknown, "approve");
        Map<String, Object> longTitle = valid();
        longTitle.put("title", "x".repeat(121));
        assertFails(longTitle, "title");
        Map<String, Object> priority = valid();
        priority.put("priority", "CRITICAL");
        assertFails(priority, "priority");
        Map<String, Object> key = valid();
        key.put("idempotency_key", "short");
        assertFails(key, "idempotency_key");
        assertFails(null, "title");
    }

    private void assertFails(Map<String, Object> args, String field) {
        assertThatThrownBy(() -> create.validate(args))
                .isInstanceOfSatisfying(
                        ToolError.class,
                        e -> org.assertj.core.api.Assertions.assertThat(e.kind())
                                .isEqualTo(ToolError.Kind.VALIDATION))
                .hasMessageContaining(field);
    }
}
