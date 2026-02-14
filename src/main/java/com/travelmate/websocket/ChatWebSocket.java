package com.travelmate.websocket;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.travelmate.config.JwtUtil;
import com.travelmate.entity.Message;
import com.travelmate.service.chat.ChatService;
import com.travelmate.utility.ConversationUtil;

import jakarta.websocket.CloseReason;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpoint;

@ServerEndpoint(value = "/ws/chat", configurator = WebSocketCorsConfigurator.class)
public class ChatWebSocket {

    private static final Map<UUID, Session> ACTIVE_USERS = new ConcurrentHashMap<>();
    private static final Gson gson = new Gson();
    private static ChatService chatService;

    // 🔥 STATIC DEBUG: This PROVES the new class is loaded
    static {
        System.out.println("=========================================");
        System.out.println("🔥 ChatWebSocket Class Loaded (v2.0)   🔥");
        System.out.println("=========================================");
    }

    public static void setChatService(ChatService service) {
        chatService = service;
        System.out.println("✅ ChatService injected into WebSocket: " + (service != null));
    }

    @OnOpen
    public void onOpen(Session session) {
        // 1. Log Connection Attempt
        System.out.println("🔵 [WS-DEBUG] Connection Attempt...");

        String token = getQueryParam(session, "token");

        // 2. Validate Token
        if (token == null) {
            System.err.println("❌ [WS-DEBUG] Token Missing in URL");
            close(session, "Missing Token");
            return;
        }

        if (!JwtUtil.isValid(token)) {
            System.err.println("❌ [WS-DEBUG] Invalid Token: " + token);
            close(session, "Invalid Token");
            return;
        }

        // 3. Extract User
        UUID userId = JwtUtil.extractUserId(token);
        session.getUserProperties().put("userId", userId);
        ACTIVE_USERS.put(userId, session);

        System.out.println("✅ [WS-DEBUG] User Connected: " + userId);

        // 4. Offline Message Delivery
        if (chatService != null) {
            try {
                System.out.println("🔍 [WS-DEBUG] Checking for unread messages...");
                List<Message> unreadMessages = chatService.getUnreadMessages(userId);
                
                if (!unreadMessages.isEmpty()) {
                    System.out.println("📤 [WS-DEBUG] Found " + unreadMessages.size() + " unread messages.");
                    List<UUID> deliveredIds = new ArrayList<>();

                    for (Message msg : unreadMessages) {
                        OutgoingMessage out = new OutgoingMessage();
                        out.from = msg.getSenderId();
                        out.message = msg.getMessage();
                        out.timestamp = Timestamp.valueOf(msg.getCreatedAt()).getTime();

                        // Synchronous send to ensure order
                        session.getBasicRemote().sendText(gson.toJson(out));
                        deliveredIds.add(msg.getId());
                    }

                    // Mark as read
                    chatService.markMessagesAsRead(deliveredIds);
                    System.out.println("✅ [WS-DEBUG] Marked messages as read.");
                } else {
                    System.out.println("📭 [WS-DEBUG] No unread messages.");
                }
            } catch (Exception e) {
                System.err.println("❌ [WS-DEBUG] Error in offline delivery: " + e.getMessage());
                e.printStackTrace();
            }
        } else {
            System.err.println("⚠️ [WS-DEBUG] ChatService is NULL!");
        }
    }

    @OnMessage
    public void onMessage(String payload, Session senderSession) {
        try {
            UUID senderId = (UUID) senderSession.getUserProperties().get("userId");
            if (senderId == null) {
                System.err.println("❌ [WS-DEBUG] Message rejected: No senderId found in session.");
                return;
            }

            ChatPayload msg = gson.fromJson(payload, ChatPayload.class);
            UUID receiverId = msg.to;
            String conversationId = ConversationUtil.buildConversationId(senderId, receiverId);
            long timestamp = System.currentTimeMillis();

            System.out.println("📨 [WS-DEBUG] Msg from " + senderId + " to " + receiverId);

            // 1. Send Online
            boolean sentOnline = sendToUser(receiverId, senderId, msg.message, timestamp);
            
            // 2. Save DB
            Message message = new Message();
            message.setSenderId(senderId);
            message.setReceiverId(receiverId);
            message.setConversationId(conversationId);
            message.setMessage(msg.message);
            message.setReadStatus(sentOnline); // If sent online, mark read immediately

            if (chatService != null) {
                chatService.saveMessageAsync(message);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private boolean sendToUser(UUID to, UUID from, String text, long timestamp) {
        Session session = ACTIVE_USERS.get(to);
        if (session != null && session.isOpen()) {
            OutgoingMessage out = new OutgoingMessage();
            out.from = from;
            out.message = text;
            out.timestamp = timestamp;
            session.getAsyncRemote().sendText(gson.toJson(out));
            System.out.println("⚡ [WS-DEBUG] Sent online to " + to);
            return true;
        }
        System.out.println("💤 [WS-DEBUG] User " + to + " is offline. Storing as unread.");
        return false;
    }

    @OnClose
    public void onClose(Session session) {
        UUID userId = (UUID) session.getUserProperties().get("userId");
        if (userId != null) {
            ACTIVE_USERS.remove(userId);
            System.out.println("❌ [WS-DEBUG] Disconnected: " + userId);
        }
    }

    @OnError
    public void onError(Session session, Throwable error) {
        System.err.println("❌ [WS-DEBUG] Error: " + error.getMessage());
    }

    private String getQueryParam(Session session, String key) {
        if (session.getRequestParameterMap() == null) return null;
        return session.getRequestParameterMap()
                .getOrDefault(key, java.util.List.of())
                .stream()
                .findFirst()
                .orElse(null);
    }

    private void close(Session session, String reason) {
        try {
            session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, reason));
        } catch (Exception ignored) {}
    }

    static class ChatPayload { UUID to; String message; }
    static class OutgoingMessage { UUID from; String message; long timestamp; }
}