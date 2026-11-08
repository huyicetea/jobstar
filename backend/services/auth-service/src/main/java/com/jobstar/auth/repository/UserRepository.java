package com.jobstar.auth.repository;

import com.jobstar.auth.model.entity.User;
import com.jobstar.auth.model.enums.Role;
import com.jobstar.auth.model.enums.UserStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findByRoleAndStatus(Role role, UserStatus status);
}
