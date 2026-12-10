package com.opengym.repository;

import java.util.List;

import com.opengym.domain.OwnerUser;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OwnerUserRepository extends JpaRepository<OwnerUser, OwnerUser.Key> {

    List<OwnerUser> findByUserId(Long userId);

    boolean existsByOwnerIdAndUserId(Long ownerId, Long userId);
}
