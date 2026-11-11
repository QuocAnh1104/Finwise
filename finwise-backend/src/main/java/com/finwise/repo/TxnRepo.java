package com.finwise.repo;

import com.finwise.entity.Txn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TxnRepo extends JpaRepository<Txn, String>, JpaSpecificationExecutor<Txn> {

    Optional<Txn> findByIdAndUserId(String id, String userId);

    Optional<Txn> findByUserIdAndExternalId(String userId, String externalId);

    List<Txn> findByUserIdAndExternalIdIn(String userId, Collection<String> externalIds);

    @Modifying
    @Query("delete from Txn t where t.userId = :userId and t.externalId in :externalIds")
    int deleteByExternalIds(String userId, Collection<String> externalIds);

    List<Txn> findByUserIdAndMerchantKey(String userId, String merchantKey);

    /** Giao dịch đã ghi sổ trong khoảng ngày (dữ liệu nguồn cho mọi phép tính phân tích). */
    @Query("select t from Txn t where t.userId = :userId and t.status = 'posted' and t.date between :from and :to")
    List<Txn> posted(String userId, LocalDate from, LocalDate to);

    @Query("select min(t.date) from Txn t where t.userId = :userId and t.status = 'posted'")
    LocalDate firstPostedDate(String userId);

    List<Txn> findTop5ByUserIdOrderByDateDescCreatedAtDesc(String userId);

    @Query("select count(t) from Txn t where t.userId = :userId and t.merchantKey = :merchantKey and t.id <> :excludeId and t.date < :before")
    long countMerchantBefore(String userId, String merchantKey, String excludeId, LocalDate before);

    @Query("select t from Txn t where t.userId = :userId and t.categoryId = :categoryId and t.status = 'posted' and t.amount < 0 and t.date >= :from and t.id <> :excludeId")
    List<Txn> categoryHistory(String userId, String categoryId, LocalDate from, String excludeId);

    @Query("select t from Txn t where t.userId = :userId and t.createdAt >= :since and t.status = 'posted' and t.amount < 0")
    List<Txn> newExpensesSince(String userId, Instant since);
}
