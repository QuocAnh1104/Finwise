package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "conversations")
public class Conversation extends UuidEntity {

    private String userId;
    private String title;
    /** true = tiêu đề còn tự đặt (đổi theo câu hỏi đầu); false = người dùng đã đổi tên */
    private boolean titleAuto = true;
    private String contextJson;
    /** Tiêu đề + nội dung đã bỏ dấu, phục vụ tìm kiếm CHAT-01 */
    private String searchText = "";
    private int messageCount;
    private Instant createdAt;
    private Instant lastMessageAt;
}
