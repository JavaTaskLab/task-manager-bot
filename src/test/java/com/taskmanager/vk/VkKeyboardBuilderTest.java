package com.taskmanager.vk;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("VkKeyboardBuilder — генерация JSON клавиатуры")
class VkKeyboardBuilderTest {

    @Test
    @DisplayName("собирает валидный JSON с рядами и кнопками")
    void buildsValidKeyboardJson() {
        String jsonStr = VkKeyboardBuilder.create()
                .oneTime(true)
                .addRow()
                .addTextButton("Мои задачи", "primary")
                .addTextButton("Все задачи", "secondary")
                .addRow()
                .addTextButton("Помощь", "positive")
                .build();

        JsonObject json = JsonParser.parseString(jsonStr).getAsJsonObject();
        assertTrue(json.get("one_time").getAsBoolean());
        assertEquals(2, json.getAsJsonArray("buttons").size());
        assertEquals(2, json.getAsJsonArray("buttons").get(0).getAsJsonArray().size());
    }
}
