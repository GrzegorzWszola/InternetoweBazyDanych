package com.backend.services;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.backend.api.model.CreateReservationRequest;
import com.backend.api.model.HistoryEntry;
import com.backend.api.model.HistoryStatus;
import com.backend.api.model.IssueEquipmentRequest;
import com.backend.api.model.ReservationArchiveResponse;
import com.backend.api.model.ReservationPage;
import com.backend.api.model.ReservationResponse;
import com.backend.api.model.ReturnEquipmentRequest;
import com.backend.entities.AppUser;
import com.backend.entities.ArchiveReason;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.ItemCondition;
import com.backend.entities.Reservation;
import com.backend.entities.ReservationArchive;
import com.backend.entities.ReservationStatus;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.ReservationArchiveRepository;
import com.backend.repositories.ReservationRepository;

@Service
public class ReservationService {

    /** Maximum length of a standard request, in days (both dates included). */
    public static final int MAX_STANDARD_DAYS = 14;
    /** Maximum length of a long-term (semester / grant) request - F10. */
    public static final int MAX_LONG_TERM_DAYS = 180;
    /** Clearance level that makes a user an employee (Pracownik) - may make long-term requests. */
    public static final ClearanceLevel EMPLOYEE_LEVEL = ClearanceLevel.ADVANCED;

    private final ReservationRepository reservationRepository;
    private final ReservationArchiveRepository reservationArchiveRepository;
    private final EquipmentItemRepository equipmentItemRepository;
    private final AppUserRepository userRepository;

    public ReservationService(ReservationRepository reservationRepository,
                              ReservationArchiveRepository reservationArchiveRepository,
                              EquipmentItemRepository equipmentItemRepository,
                              AppUserRepository userRepository) {
        this.reservationRepository = reservationRepository;
        this.reservationArchiveRepository = reservationArchiveRepository;
        this.equipmentItemRepository = equipmentItemRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public ReservationResponse createReservation(CreateReservationRequest request) {
        AppUser currentUser = getCurrentUser();

        if (request == null || request.getItemId() == null || request.getStartDate() == null || request.getEndDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Item ID, start date, and end date are required");
        }

        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date cannot be after end date");
        }

        EquipmentItem item = equipmentItemRepository.findById(request.getItemId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + request.getItemId()));

        // status = technical availability only (in service / retired); bookings are checked by dates below
        if (item.getStatus() != EquipmentStatus.AVAILABLE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Equipment item cannot be lent (status: " + item.getStatus() + ")");
        }

        // Check clearance level
        if (item.getModel() != null && item.getModel().getHazardClass() != null
                && item.getModel().getHazardClass().getRequiredLevel() != null) {
            ClearanceLevel required = item.getModel().getHazardClass().getRequiredLevel();
            ClearanceLevel userLevel = currentUser.getClearanceLevel();
            if (userLevel == null || userLevel.ordinal() < required.ordinal()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "User clearance level is insufficient for this equipment");
            }
        }

        // F10: request length; long-term requests only for employees and with a purpose
        boolean longTerm = Boolean.TRUE.equals(request.getLongTerm());
        String purpose = request.getPurpose() != null ? request.getPurpose().trim() : null;
        long days = ChronoUnit.DAYS.between(request.getStartDate(), request.getEndDate()) + 1;
        if (longTerm) {
            ClearanceLevel userLevel = currentUser.getClearanceLevel();
            if (userLevel == null || userLevel.ordinal() < EMPLOYEE_LEVEL.ordinal()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Long-term reservations are available only for employees (clearance " + EMPLOYEE_LEVEL + " or higher)");
            }
            if (purpose == null || purpose.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "A long-term reservation requires a purpose (course or grant)");
            }
            if (days > MAX_LONG_TERM_DAYS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "A long-term reservation can last at most " + MAX_LONG_TERM_DAYS + " days");
            }
        } else {
            purpose = null;
            if (days > MAX_STANDARD_DAYS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "A standard reservation can last at most " + MAX_STANDARD_DAYS + " days; use a long-term reservation");
            }
        }

        boolean isBooked = reservationRepository.existsOverlapping(
                item.getId(),
                request.getStartDate(),
                request.getEndDate(),
                List.of(ReservationStatus.PENDING, ReservationStatus.APPROVED, ReservationStatus.ISSUED)
        );
        if (isBooked) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Equipment item is already booked in the requested period");
        }

        Reservation reservation = new Reservation();
        reservation.setUser(currentUser);
        reservation.setItem(item);
        reservation.setStartDate(request.getStartDate());
        reservation.setEndDate(request.getEndDate());
        reservation.setStatus(ReservationStatus.PENDING);
        reservation.setCreatedAt(LocalDateTime.now());
        reservation.setLongTerm(longTerm);
        reservation.setPurpose(purpose);

        Reservation saved = reservationRepository.save(reservation);
        return mapToResponse(saved);
    }

    @Transactional
    public ReservationResponse cancelReservation(Long id) {
        AppUser currentUser = getCurrentUser();
        Reservation reservation = findReservationById(id);

        if (currentUser.getRole() != Role.ADMIN && !reservation.getUser().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only cancel your own reservations");
        }

        if (reservation.getStatus() != ReservationStatus.PENDING && reservation.getStatus() != ReservationStatus.APPROVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot cancel reservation with status " + reservation.getStatus());
        }

        String cancelReason = currentUser.getRole() == Role.ADMIN && !reservation.getUser().getId().equals(currentUser.getId())
                ? "Anulowane przez administratora"
                : "Anulowane przez uzytkownika";
        archiveReservation(reservation, ArchiveReason.CANCELLED, cancelReason);
        ReservationResponse response = mapToResponse(reservation);
        reservationRepository.delete(reservation);
        return response;
    }

    @Transactional
    public ReservationResponse approveReservation(Long id) {
        AppUser currentUser = getCurrentUser();
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can approve reservations");
        }

        Reservation reservation = findReservationById(id);
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only PENDING reservations can be approved");
        }

        // The unit stays AVAILABLE: other periods can still be booked (collisions via existsOverlapping)
        reservation.setStatus(ReservationStatus.APPROVED);

        Reservation saved = reservationRepository.save(reservation);
        return mapToResponse(saved);
    }

    @Transactional
    public ReservationResponse rejectReservation(Long id, String reason) {
        AppUser currentUser = getCurrentUser();
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can reject reservations");
        }

        Reservation reservation = findReservationById(id);
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only PENDING reservations can be rejected");
        }

        String rejectReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Odrzucone przez administratora";
        archiveReservation(reservation, ArchiveReason.REJECTED, rejectReason);
        ReservationResponse response = mapToResponse(reservation);
        reservationRepository.delete(reservation);
        return response;
    }

    @Transactional
    public ReservationResponse issueEquipment(Long id, IssueEquipmentRequest request) {
        AppUser currentUser = getCurrentUser();
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can issue equipment");
        }

        Reservation reservation = findReservationById(id);
        if (reservation.getStatus() != ReservationStatus.APPROVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only APPROVED reservations can be issued");
        }

        reservation.setStatus(ReservationStatus.ISSUED);
        reservation.setIssuedAt(LocalDateTime.now());
        if (request != null && request.getIssueNote() != null) {
            reservation.setIssueNote(request.getIssueNote());
        }

        Reservation saved = reservationRepository.save(reservation);
        return mapToResponse(saved);
    }

    @Transactional
    public ReservationResponse returnEquipment(Long id, ReturnEquipmentRequest request) {
        AppUser currentUser = getCurrentUser();
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can accept returned equipment");
        }

        Reservation reservation = findReservationById(id);
        if (reservation.getStatus() != ReservationStatus.ISSUED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only ISSUED reservations can be returned");
        }

        reservation.setStatus(ReservationStatus.RETURNED);
        reservation.setReturnedAt(LocalDateTime.now());
        if (request != null && request.getReturnNote() != null) {
            reservation.setReturnNote(request.getReturnNote());
        }

        EquipmentItem item = reservation.getItem();
        if (item != null) {
            // Update the current condition of the unit; returnNote stays as the history of this particular return
            if (request != null && request.getCondition() != null) {
                item.setCondition(ItemCondition.valueOf(request.getCondition().getValue()));
            }
            if (request != null && request.getConditionDetails() != null && !request.getConditionDetails().isEmpty()) {
                item.setConditionDetails(request.getConditionDetails());
            }
            equipmentItemRepository.save(item);
        }

        Reservation saved = reservationRepository.save(reservation);
        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public ReservationResponse getReservation(Long id) {
        AppUser currentUser = getCurrentUser();
        Reservation reservation = findReservationById(id);

        if (currentUser.getRole() != Role.ADMIN && !reservation.getUser().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to view this reservation");
        }

        return mapToResponse(reservation);
    }

    /*
     * History (goal C5). Requests in progress and completed loans (RETURNED, with issue/return notes)
     * stay in reservation; rejected and cancelled requests are moved to reservation_archive.
     * A full history therefore joins both tables.
     */

    /** Full history of one equipment unit (GET /api/equipment/{id}/history, ADMIN). */
    @Transactional(readOnly = true)
    public List<HistoryEntry> getEquipmentHistory(Long itemId) {
        requireAdmin("Only admins can view equipment history");
        if (!equipmentItemRepository.existsById(itemId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + itemId);
        }
        return mergeHistory(reservationRepository.findByItemIdOrderByCreatedAtDesc(itemId),
                reservationArchiveRepository.findByItemId(itemId));
    }

    /** Full history of one user (GET /api/users/{id}/history, ADMIN). */
    @Transactional(readOnly = true)
    public List<HistoryEntry> getUserHistory(Long userId) {
        requireAdmin("Only admins can view user history");
        if (!userRepository.existsById(userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found with id: " + userId);
        }
        return mergeHistory(reservationRepository.findByUserIdOrderByCreatedAtDesc(userId),
                reservationArchiveRepository.findByUserId(userId));
    }

    private void requireAdmin(String message) {
        if (getCurrentUser().getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    private List<HistoryEntry> mergeHistory(List<Reservation> reservations, List<ReservationArchive> archived) {
        List<HistoryEntry> entries = new ArrayList<>();
        reservations.forEach(r -> entries.add(mapToHistoryEntry(r)));
        archived.forEach(a -> entries.add(mapToHistoryEntry(a)));
        entries.sort(Comparator.comparing(HistoryEntry::getCreatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return entries;
    }

    private HistoryEntry mapToHistoryEntry(Reservation r) {
        HistoryEntry entry = new HistoryEntry()
                .requestId(r.getId())
                .archived(false)
                .startDate(r.getStartDate())
                .endDate(r.getEndDate())
                .issueNote(r.getIssueNote())
                .returnNote(r.getReturnNote())
                .longTerm(r.isLongTerm())
                .purpose(r.getPurpose());
        if (r.getStatus() != null) {
            entry.setStatus(HistoryStatus.fromValue(r.getStatus().name()));
        }
        fillUserAndItem(entry, r.getUser(), r.getItem());
        entry.setCreatedAt(toOffset(r.getCreatedAt()));
        entry.setIssuedAt(toOffset(r.getIssuedAt()));
        entry.setReturnedAt(toOffset(r.getReturnedAt()));
        return entry;
    }

    private HistoryEntry mapToHistoryEntry(ReservationArchive a) {
        HistoryEntry entry = new HistoryEntry()
                .requestId(a.getOriginalId())
                .archived(true)
                .startDate(a.getStartDate())
                .endDate(a.getEndDate())
                .reason(a.getReason())
                .longTerm(a.isLongTerm())
                .purpose(a.getPurpose());
        if (a.getFinalStatus() != null) {
            entry.setStatus(HistoryStatus.fromValue(a.getFinalStatus().name()));
        }
        fillUserAndItem(entry, a.getUser(), a.getItem());
        entry.setCreatedAt(toOffset(a.getCreatedAt()));
        entry.setArchivedAt(toOffset(a.getArchivedAt()));
        return entry;
    }

    private void fillUserAndItem(HistoryEntry entry, AppUser user, EquipmentItem item) {
        if (user != null) {
            entry.setUserId(user.getId());
            entry.setUserName(user.getFirstName() + " " + user.getLastName());
        }
        if (item != null) {
            entry.setItemId(item.getId());
            entry.setInventoryNumber(item.getInventoryNumber());
            if (item.getModel() != null) {
                entry.setModelName(item.getModel().getName());
            }
        }
    }

    private static OffsetDateTime toOffset(LocalDateTime value) {
        return value != null ? value.atZone(ZoneId.systemDefault()).toOffsetDateTime() : null;
    }

    /** Rejected and cancelled requests of the current user, so the user learns about the decision. */
    @Transactional(readOnly = true)
    public List<ReservationArchiveResponse> listMyArchivedReservations() {
        AppUser currentUser = getCurrentUser();
        return reservationArchiveRepository.findByUserId(currentUser.getId()).stream()
                .sorted(Comparator.comparing(ReservationArchive::getArchivedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::mapToArchiveResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ReservationPage listMyReservations(Integer page, Integer size) {
        AppUser currentUser = getCurrentUser();
        int pageIndex = (page != null && page >= 0) ? page : 0;
        int pageSize  = (size != null && size > 0)  ? size : 20;

        Pageable pageable = PageRequest.of(pageIndex, pageSize);
        Page<Reservation> reservationPage = reservationRepository.findByUserId(currentUser.getId(), pageable);
        return mapToPage(reservationPage);
    }

    @Transactional(readOnly = true)
    public ReservationPage listReservations(com.backend.api.model.ReservationStatus status, Integer page, Integer size) {
        AppUser currentUser = getCurrentUser();
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can list all reservations");
        }

        int pageIndex = (page != null && page >= 0) ? page : 0;
        int pageSize  = (size != null && size > 0)  ? size : 20;

        Pageable pageable = PageRequest.of(pageIndex, pageSize);
        Page<Reservation> reservationPage;
        if (status != null) {
            ReservationStatus entityStatus = ReservationStatus.valueOf(status.getValue());
            reservationPage = reservationRepository.findByStatus(entityStatus, pageable);
        } else {
            reservationPage = reservationRepository.findAll(pageable);
        }

        return mapToPage(reservationPage);
    }

    private Reservation findReservationById(Long id) {
        return reservationRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation not found with id: " + id));
    }

    private void archiveReservation(Reservation reservation, ArchiveReason reason, String reasonNote) {
        ReservationArchive archive = new ReservationArchive();
        archive.setOriginalId(reservation.getId());
        archive.setUser(reservation.getUser());
        archive.setItem(reservation.getItem());
        archive.setStartDate(reservation.getStartDate());
        archive.setEndDate(reservation.getEndDate());
        archive.setFinalStatus(reason);
        archive.setCreatedAt(reservation.getCreatedAt());
        archive.setArchivedAt(LocalDateTime.now());
        archive.setReason(reasonNote);
        archive.setLongTerm(reservation.isLongTerm());
        archive.setPurpose(reservation.getPurpose());
        reservationArchiveRepository.save(archive);
    }

    private AppUser getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        return userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
    }

    public ReservationResponse mapToResponse(Reservation reservation) {
        ReservationResponse response = new ReservationResponse();
        response.setId(reservation.getId());
        if (reservation.getUser() != null) {
            response.setUserId(reservation.getUser().getId());
            response.setUserName(reservation.getUser().getFirstName() + " " + reservation.getUser().getLastName());
        }
        if (reservation.getItem() != null) {
            EquipmentItem item = reservation.getItem();
            response.setItemId(item.getId());
            response.setInventoryNumber(item.getInventoryNumber());
            response.setSerialNumber(item.getSerialNumber());
            if (item.getModel() != null) {
                response.setModelName(item.getModel().getName());
            }
        }
        response.setStartDate(reservation.getStartDate());
        response.setEndDate(reservation.getEndDate());
        if (reservation.getStatus() != null) {
            response.setStatus(com.backend.api.model.ReservationStatus.fromValue(reservation.getStatus().name()));
        }
        if (reservation.getCreatedAt() != null) {
            response.setCreatedAt(reservation.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        if (reservation.getIssuedAt() != null) {
            response.setIssuedAt(reservation.getIssuedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        if (reservation.getReturnedAt() != null) {
            response.setReturnedAt(reservation.getReturnedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        response.setIssueNote(reservation.getIssueNote());
        response.setReturnNote(reservation.getReturnNote());
        response.setLongTerm(reservation.isLongTerm());
        response.setPurpose(reservation.getPurpose());
        return response;
    }

    private ReservationArchiveResponse mapToArchiveResponse(ReservationArchive archive) {
        ReservationArchiveResponse response = new ReservationArchiveResponse();
        response.setId(archive.getId());
        response.setOriginalId(archive.getOriginalId());
        if (archive.getUser() != null) {
            response.setUserId(archive.getUser().getId());
            response.setUserName(archive.getUser().getFirstName() + " " + archive.getUser().getLastName());
        }
        if (archive.getItem() != null) {
            EquipmentItem item = archive.getItem();
            response.setItemId(item.getId());
            response.setInventoryNumber(item.getInventoryNumber());
            if (item.getModel() != null) {
                response.setModelName(item.getModel().getName());
            }
        }
        response.setStartDate(archive.getStartDate());
        response.setEndDate(archive.getEndDate());
        if (archive.getFinalStatus() != null) {
            response.setFinalStatus(com.backend.api.model.ArchiveReason.fromValue(archive.getFinalStatus().name()));
        }
        if (archive.getCreatedAt() != null) {
            response.setCreatedAt(archive.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        if (archive.getArchivedAt() != null) {
            response.setArchivedAt(archive.getArchivedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        }
        response.setReason(archive.getReason());
        response.setLongTerm(archive.isLongTerm());
        response.setPurpose(archive.getPurpose());
        return response;
    }

    private ReservationPage mapToPage(Page<Reservation> reservationPage) {
        List<ReservationResponse> content = reservationPage.getContent().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());

        return new ReservationPage()
                .content(content)
                .page(reservationPage.getNumber())
                .size(reservationPage.getSize())
                .totalElements(reservationPage.getTotalElements())
                .totalPages(reservationPage.getTotalPages());
    }
}
