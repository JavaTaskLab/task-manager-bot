package com.taskmanager.vk.dto;

public class VkMessage {
    public int peer_id;
    public String text;
    public int from_id;
    /** JSON string payload returned by VK when a user presses a keyboard button. */
    public String payload;
}
