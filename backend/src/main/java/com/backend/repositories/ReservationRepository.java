package com.backend.repositories;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.backend.entities.Reservation;
import com.backend.entities.ReservationStatus;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    Page<Reservation> findByUserId(Long userId, Pageable pageable);

    Page<Reservation> findByStatus(ReservationStatus status, Pageable pageable);

    boolean existsByItemId(Long itemId);

    List<Reservation> findByItemIdOrderByCreatedAtDesc(Long itemId);

    List<Reservation> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** F11: loans issued and not returned whose end date is before the given day (oldest end date first) */
    @Query("SELECT r FROM Reservation r " +
           "JOIN FETCH r.user " +
           "JOIN FETCH r.item i " +
           "JOIN FETCH i.model " +
           "WHERE r.status = com.backend.entities.ReservationStatus.ISSUED " +
           "AND r.endDate < :asOf " +
           "ORDER BY r.endDate ASC")
    List<Reservation> findOverdue(@Param("asOf") LocalDate asOf);

    @Query("SELECT r FROM Reservation r " +
           "WHERE r.item.id = :itemId " +
           "AND r.status IN :statuses " +
           "AND r.startDate <= :endDate " +
           "AND r.endDate >= :startDate " +
           "ORDER BY r.startDate")
    List<Reservation> findOverlapping(
            @Param("itemId") Long itemId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("statuses") Collection<ReservationStatus> statuses);

    @Query("SELECT CASE WHEN COUNT(r) > 0 THEN true ELSE false END FROM Reservation r " +
           "WHERE r.item.id = :itemId " +
           "AND r.status IN :statuses " +
           "AND r.startDate <= :endDate " +
           "AND r.endDate >= :startDate")
    boolean existsOverlapping(
            @Param("itemId") Long itemId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("statuses") Collection<ReservationStatus> statuses);
}
