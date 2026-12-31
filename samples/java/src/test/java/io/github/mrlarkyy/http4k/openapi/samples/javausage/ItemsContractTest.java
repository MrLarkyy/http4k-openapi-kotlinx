package io.github.mrlarkyy.http4k.openapi.samples.javausage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import kotlinx.serialization.json.Json;
import kotlinx.serialization.json.JsonElement;
import kotlinx.serialization.json.JsonObject;
import org.http4k.core.Method;
import org.http4k.core.Request;
import org.junit.jupiter.api.Test;

class ItemsContractTest {
    private static final String SCHEMAS = """
            {
              "Inner": {"type": "object", "properties": {"id": {"type": "string"}}, "required": ["id"]},
              "Item": {
                "type": "object",
                "properties": {
                  "name": {"type": "string"},
                  "count": {"type": "integer", "format": "int32"},
                  "inner": {"$ref": "#/components/schemas/Inner"}
                },
                "required": ["name", "count", "inner"]
              }
            }
            """;

    @Test
    void theJavaContractDescribesItsBodiesWithComponentSchemas() {
        String body = ItemsContract.create()
                .invoke(Request.create(Method.GET, "/openapi.json"))
                .bodyString();
        JsonElement document = Json.Default.parseToJsonElement(body);
        JsonElement itemRef = Json.Default.parseToJsonElement("""
                {"$ref": "#/components/schemas/Item"}
                """);

        assertEquals(Json.Default.parseToJsonElement(SCHEMAS), at(document, "components", "schemas"));
        assertEquals(itemRef, at(document, "paths", "/items", "post", "requestBody", "content",
                "application/json", "schema"));
        assertEquals(itemRef, at(document, "paths", "/items", "post", "responses", "200", "content",
                "application/json", "schema"));
    }

    private static JsonElement at(JsonElement element, String... path) {
        JsonElement current = element;
        for (String key : path) {
            current = ((JsonObject) current).get(key);
        }
        return current;
    }
}
