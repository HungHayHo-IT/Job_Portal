package com.example.BE.repository;

import com.example.BE.entity.ApplicationStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApplicationStatusHistoryRepository extends JpaRepository<ApplicationStatusHistory, Long> {

    // Sắp xếp phụ theo id ASC để thứ tự timeline ổn định khi nhiều mốc rơi vào cùng 1 giây TIMESTAMP của MySQL.
    List<ApplicationStatusHistory> findByApplicationIdOrderByCreatedAtAscIdAsc(Long applicationId);
}
