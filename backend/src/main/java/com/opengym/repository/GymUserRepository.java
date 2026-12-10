package com.opengym.repository;

import java.util.List;
import java.util.Optional;

import com.opengym.domain.GymUser;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GymUserRepository extends JpaRepository<GymUser, Long> {

    List<GymUser> findByUserId(Long userId);

    List<GymUser> findByUserIdAndActiveTrue(Long userId);

    Optional<GymUser> findByGymIdAndUserId(Long gymId, Long userId);

    boolean existsByGymIdAndUserId(Long gymId, Long userId);

    List<GymUser> findByGymIdAndRole(Long gymId, GymUser.Role role);

    List<GymUser> findByGymIdAndRoleAndActiveTrue(Long gymId, GymUser.Role role);
}
