package com.rubricai.auth.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    /*
     * Both lookups compare lower(email) on purpose: that is exactly the expression indexed by
     * ux_users_email_lower in V1, so they use the index. Callers pass an already lower-cased email.
     */

    @Query("select u from User u where lower(u.email) = :email")
    Optional<User> findByNormalizedEmail(@Param("email") String email);

    @Query("select count(u) > 0 from User u where lower(u.email) = :email")
    boolean existsByNormalizedEmail(@Param("email") String email);
}
