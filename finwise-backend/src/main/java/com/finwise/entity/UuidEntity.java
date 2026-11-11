package com.finwise.entity;

import com.finwise.common.Ids;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import lombok.Getter;
import lombok.Setter;

/** Khóa chính UUID v4 dạng chuỗi (API_CONTRACT §1 "ID"), sinh khi lưu lần đầu. */
@Getter
@Setter
@MappedSuperclass
public abstract class UuidEntity {

    @Id
    @Column(length = 36)
    private String id;

    @PrePersist
    void assignId() {
        if (id == null) {
            id = Ids.uuid();
        }
    }
}
