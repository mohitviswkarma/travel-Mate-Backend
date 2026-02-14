package com.travelmate.repository.chat;

import com.travelmate.entity.Message;
import com.travelmate.config.HibernateConfig;
import org.hibernate.Session;
import org.hibernate.Transaction;
import org.hibernate.query.Query;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class MessageDAO {

    public void saveMessage(Message message) {
        Transaction tx = null;
        try (Session session = HibernateConfig.getSessionFactory().openSession()) {
            tx = session.beginTransaction();
            session.persist(message);
            tx.commit();
        } catch (Exception e) {
            if (tx != null) tx.rollback();
            throw e;
        }
    }

    public List<Message> getConversationMessages(String conversationId, int offset, int limit) {
        try (Session session = HibernateConfig.getSessionFactory().openSession()) {
            return session.createQuery(
                    "FROM Message m WHERE m.conversationId = :cid ORDER BY m.createdAt DESC", Message.class)
                    .setParameter("cid", conversationId)
                    .setFirstResult(offset)
                    .setMaxResults(limit)
                    .list();
        }
    }

    // 🔥 NEW: Get messages that are NOT read for this receiver
    public List<Message> getUnreadMessages(UUID receiverId) {
        try (Session session = HibernateConfig.getSessionFactory().openSession()) {
            return session.createQuery(
                    "FROM Message m WHERE m.receiverId = :uid AND m.readStatus = false ORDER BY m.createdAt ASC", 
                    Message.class)
                    .setParameter("uid", receiverId)
                    .list();
        } catch (Exception e) {
            e.printStackTrace();
            return Collections.emptyList();
        }
    }

    // 🔥 NEW: Mark specific messages as read
    public void markMessagesAsRead(List<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return;

        Transaction tx = null;
        try (Session session = HibernateConfig.getSessionFactory().openSession()) {
            tx = session.beginTransaction();
            Query query = session.createQuery("UPDATE Message m SET m.readStatus = true WHERE m.id IN (:ids)");
            query.setParameter("ids", messageIds);
            query.executeUpdate();
            tx.commit();
        } catch (Exception e) {
            if (tx != null) tx.rollback();
            e.printStackTrace();
        }
    }
}