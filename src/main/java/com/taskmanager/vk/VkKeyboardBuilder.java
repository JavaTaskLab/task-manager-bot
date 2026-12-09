package com.taskmanager.vk;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

public class VkKeyboardBuilder {
    private boolean oneTime = false;
    private final List<List<Button>> buttons = new ArrayList<>();

    public static VkKeyboardBuilder create() { return new VkKeyboardBuilder(); }

    public VkKeyboardBuilder oneTime(boolean oneTime) {
        this.oneTime = oneTime;
        return this;
    }

    public VkKeyboardBuilder addRow() {
        buttons.add(new ArrayList<>());
        return this;
    }

    public VkKeyboardBuilder addTextButton(String label, String color) {
        return addTextButton(label, color, null);
    }

    /** Adds a text button whose structured payload is returned by VK on click. */
    public VkKeyboardBuilder addTextButton(String label, String color, String commandPayload) {
        if (buttons.isEmpty()) addRow();
        String payload = null;
        if (commandPayload != null && !commandPayload.isBlank()) {
            JsonObject payloadObject = new JsonObject();
            payloadObject.addProperty("command", commandPayload);
            payload = payloadObject.toString();
        }
        buttons.get(buttons.size() - 1).add(new Button(new Action("text", label, payload), color));
        return this;
    }

    public String build() {
        return new GsonBuilder().create().toJson(new Keyboard(oneTime, buttons));
    }

    private static class Keyboard {
        boolean one_time;
        List<List<Button>> buttons;
        Keyboard(boolean one_time, List<List<Button>> buttons) {
            this.one_time = one_time; this.buttons = buttons;
        }
    }
    private static class Button {
        Action action; String color;
        Button(Action action, String color) { this.action = action; this.color = color; }
    }
    private static class Action {
        String type; String label; String payload;
        Action(String type, String label, String payload) {
            this.type = type; this.label = label; this.payload = payload;
        }
    }
}