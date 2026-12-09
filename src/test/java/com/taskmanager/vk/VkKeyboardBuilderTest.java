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
    @Test
    @DisplayName("добавляет JSON-string payload к кнопке подтверждения")
    void buildsButtonWithCommandPayload() {
        String jsonStr = VkKeyboardBuilder.create()
                .oneTime(true)
                .addRow()
                .addTextButton("Удалить навсегда", "negative", "/purge 15 confirm")
                .build();

        JsonObject json = JsonParser.parseString(jsonStr).getAsJsonObject();
        JsonObject action = json.getAsJsonArray("buttons").get(0)
                .getAsJsonArray().get(0).getAsJsonObject().getAsJsonObject("action");
        assertEquals("Удалить навсегда", action.get("label").getAsString());
        assertTrue(action.get("payload").isJsonPrimitive());
        JsonObject payload = JsonParser.parseString(action.get("payload").getAsString()).getAsJsonObject();
        assertEquals("/purge 15 confirm", payload.get("command").getAsString());
    }

}
