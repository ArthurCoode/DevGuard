package com.devguard.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * O Spring Data gera a implementação a partir do NOME do método:
 * findByEmail vira "select ... from users where email = ?".
 * Sempre passe o e-mail já normalizado com User.normalizeEmail().
 */
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);
}
