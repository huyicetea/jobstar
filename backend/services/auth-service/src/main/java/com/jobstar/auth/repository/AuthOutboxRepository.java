package com.jobstar.auth.repository;

import com.jobstar.auth.model.entity.AuthOutboxEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthOutboxRepository extends JpaRepository<AuthOutboxEvent, UUID> {
}
