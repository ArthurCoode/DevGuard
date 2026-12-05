package com.devguard.organization;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    boolean existsBySlug(String slug);

    /**
     * Trava a linha da organização ("SELECT ... FOR UPDATE") até o fim da
     * transação. Usamos como um "cadeado" para mudanças de membros: duas
     * operações na MESMA organização passam a acontecer uma de cada vez.
     *
     * Exemplo do problema que isso resolve: a empresa tem 2 OWNERs e cada um
     * tenta rebaixar o outro ao mesmo tempo. Sem trava, as duas transações
     * contam "2 owners", as duas aprovam, e a empresa fica SEM dono.
     * Com trava, a segunda espera a primeira terminar, conta "1 owner" e recusa.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Organization o where o.id = :id")
    Optional<Organization> findByIdForUpdate(@Param("id") UUID id);
}
