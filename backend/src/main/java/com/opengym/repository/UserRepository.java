package com.opengym.repository;

import java.util.Optional;

import com.opengym.domain.User;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findFirstByEmailStartingWithIgnoreCase(String prefix);

    boolean existsByEmailIgnoreCase(String email);
}
