package com.specshield.agentgate.mcp;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validates tool arguments against the tool's own input schema (JSON Schema 2020-12), so the schema an agent sees in
 * {@code tools/list} is exactly what is enforced. Messages name the field, e.g. {@code $: required property 'title' not
 * found}; they never echo argument values.
 */
final class ArgumentValidator {

    private static final int MAX_MESSAGES = 5;

    private final Schema schema;
    private final JsonMapper json;

    ArgumentValidator(Map<String, Object> inputSchema, JsonMapper json) {
        this.json = json;
        this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(json.valueToTree(inputSchema));
    }

    /** Throws {@link ToolError.Kind#VALIDATION} listing up to five problems. */
    void validate(Map<String, Object> arguments) {
        JsonNode node = json.valueToTree(arguments == null ? Map.of() : arguments);
        List<Error> errors = schema.validate(node);
        if (!errors.isEmpty()) {
            String message = errors.stream()
                    .limit(MAX_MESSAGES)
                    .map(ArgumentValidator::describe)
                    .distinct()
                    .collect(Collectors.joining("; "));
            throw new ToolError(ToolError.Kind.VALIDATION, "Invalid arguments: " + message);
        }
    }

    /**
     * The field, then the rule: {@code title: must be at most 120 characters long}. Problems with the object itself
     * (a missing or unknown property) already name the property. Messages never echo argument values.
     */
    static String describe(Error error) {
        String location = error.getInstanceLocation() == null
                ? "$"
                : error.getInstanceLocation().toString();
        String field = location.startsWith("$.") ? location.substring(2) : location.equals("$") ? "" : location;
        String message = error.getMessage();
        String text = field.isEmpty() ? message : field + ": " + message;
        return text.length() > 200 ? text.substring(0, 200) : text;
    }
}
