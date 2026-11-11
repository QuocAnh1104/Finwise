package com.finwise.repo;

import com.finwise.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AuditLogRepo extends JpaRepository<AuditLog, String>, JpaSpecificationExecutor<AuditLog> {

    /** Xóa tài khoản: giữ nhật ký nhưng ẩn danh hóa (BACKEND_MODULES_AND_APIS §7). */
    @Modifying
    @Query("update AuditLog a set a.userId = null, a.userName = null, a.userEmail = null where a.userId = :userId")
    int anonymize(String userId);
}
