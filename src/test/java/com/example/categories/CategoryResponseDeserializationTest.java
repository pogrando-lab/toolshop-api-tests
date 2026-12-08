package com.example.categories;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoryResponseDeserializationTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void deserializesNullParentAndNestedSubcategories() throws Exception {
        String json = """
                {
                  "id": "root-id",
                  "name": "Tools",
                  "slug": "tools",
                  "parent_id": null,
                  "sub_categories": [
                    {
                      "id": "child-id",
                      "name": "Hand Tools",
                      "slug": "hand-tools",
                      "parent_id": "root-id",
                      "sub_categories": []
                    }
                  ]
                }
                """;

        CategoryResponse category = objectMapper.readValue(json, CategoryResponse.class);

        assertEquals("root-id", category.id());
        assertNull(category.parentId());
        assertNotNull(category.subCategories());
        assertFalse(category.subCategories().isEmpty());
        assertTrue(category.subCategories().get(0).isObject());
        assertEquals("child-id", category.subCategories().get(0).path("id").asText());
    }

    @Test
    void deserializesStringSubcategories() throws Exception {
        String json = """
                {
                  "id": "root-id",
                  "name": "Tools",
                  "slug": "tools",
                  "parent_id": "parent-id",
                  "sub_categories": ["child-id"]
                }
                """;

        CategoryResponse category = objectMapper.readValue(json, CategoryResponse.class);

        assertEquals("parent-id", category.parentId());
        assertNotNull(category.subCategories());
        assertEquals(1, category.subCategories().size());
        assertTrue(category.subCategories().get(0).isTextual());
        assertEquals("child-id", category.subCategories().get(0).asText());
    }
}
