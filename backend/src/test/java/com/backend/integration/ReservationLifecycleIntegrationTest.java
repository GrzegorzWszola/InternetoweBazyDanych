package com.backend.integration;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.backend.entities.AppUser;
import com.backend.entities.Category;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.Department;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentModel;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.HazardClass;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.CategoryRepository;
import com.backend.repositories.DepartmentRepository;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.EquipmentModelRepository;
import com.backend.repositories.HazardClassRepository;
import com.backend.repositories.ReservationArchiveRepository;
import com.backend.repositories.ReservationRepository;
import com.backend.services.JwtService;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class ReservationLifecycleIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private AppUserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private HazardClassRepository hazardClassRepository;
    @Autowired private EquipmentModelRepository equipmentModelRepository;
    @Autowired private EquipmentItemRepository equipmentItemRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationArchiveRepository reservationArchiveRepository;

    private String adminToken;
    private String basicToken;
    private String advancedToken;
    private Long basicUserId;
    private Long standardItemId;
    private Long specialistItemId;

    @BeforeEach
    void setUp() {
        reservationArchiveRepository.deleteAll();
        reservationRepository.deleteAll();
        equipmentItemRepository.deleteAll();
        equipmentModelRepository.deleteAll();
        hazardClassRepository.deleteAll();
        categoryRepository.deleteAll();
        departmentRepository.deleteAll();
        userRepository.deleteAll();

        AppUser admin = createUser("Admin", "User", "admin@example.com", Role.ADMIN, ClearanceLevel.SPECIALIST);
        AppUser basic = createUser("Anna", "Nowak", "student@example.com", Role.USER, ClearanceLevel.BASIC);
        AppUser advanced = createUser("Jan", "Kowalski", "employee@example.com", Role.USER, ClearanceLevel.ADVANCED);
        basicUserId = basic.getId();

        adminToken = jwtService.generateToken(admin, Instant.now().plusSeconds(3600));
        basicToken = jwtService.generateToken(basic, Instant.now().plusSeconds(3600));
        advancedToken = jwtService.generateToken(advanced, Instant.now().plusSeconds(3600));

        Category cat = new Category();
        cat.setName("Lab Instruments");
        cat = categoryRepository.save(cat);

        Department dept = new Department();
        dept.setName("Physics");
        dept = departmentRepository.save(dept);

        HazardClass highVoltage = new HazardClass();
        highVoltage.setName("High Voltage");
        highVoltage.setRequiredLevel(ClearanceLevel.SPECIALIST);
        highVoltage = hazardClassRepository.save(highVoltage);

        EquipmentModel stdModel = new EquipmentModel();
        stdModel.setName("Laptop");
        stdModel.setCategory(cat);
        stdModel.setDepartment(dept);
        stdModel = equipmentModelRepository.save(stdModel);

        EquipmentItem stdItem = new EquipmentItem();
        stdItem.setModel(stdModel);
        stdItem.setInventoryNumber("INV-STD-1");
        stdItem.setSerialNumber("SN-STD-1");
        stdItem.setStatus(EquipmentStatus.AVAILABLE);
        standardItemId = equipmentItemRepository.save(stdItem).getId();

        EquipmentModel specModel = new EquipmentModel();
        specModel.setName("30kV Power Supply");
        specModel.setCategory(cat);
        specModel.setDepartment(dept);
        specModel.setHazardClass(highVoltage);
        specModel = equipmentModelRepository.save(specModel);

        EquipmentItem specItem = new EquipmentItem();
        specItem.setModel(specModel);
        specItem.setInventoryNumber("INV-SPEC-1");
        specItem.setSerialNumber("SN-SPEC-1");
        specItem.setStatus(EquipmentStatus.AVAILABLE);
        specialistItemId = equipmentItemRepository.save(specItem).getId();
    }

    private AppUser createUser(String first, String last, String email, Role role, ClearanceLevel clearance) {
        AppUser u = new AppUser();
        u.setFirstName(first);
        u.setLastName(last);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("password123"));
        u.setRole(role);
        u.setClearanceLevel(clearance);
        return userRepository.save(u);
    }

    @Test
    void fullReservationLifecycle_approveIssueReturnOverdueAndHistory() throws Exception {
        LocalDate start = LocalDate.of(2026, 5, 1);
        LocalDate end = LocalDate.of(2026, 5, 5);

        // 1. Basic user creates reservation -> 201 PENDING
        MvcResult createRes = mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + basicToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "%s",
                                  "endDate": "%s"
                                }
                                """.formatted(standardItemId, start, end)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        Long reservationId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asLong();

        // 2. Overlapping reservation fails -> 409
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + advancedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "%s",
                                  "endDate": "%s"
                                }
                                """.formatted(standardItemId, start.plusDays(1), end.plusDays(1))))
                .andExpect(status().isConflict());

        // 3. Booked periods endpoint shows the booking
        mockMvc.perform(get("/api/equipment/" + standardItemId + "/booked-periods")
                        .header("Authorization", "Bearer " + advancedToken)
                        .param("from", "2026-05-01")
                        .param("to", "2026-05-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("PENDING"));

        // 4. Admin approves -> APPROVED
        mockMvc.perform(patch("/api/reservations/" + reservationId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // 5. Admin issues -> ISSUED
        mockMvc.perform(patch("/api/reservations/" + reservationId + "/issue")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "issueNote": "Issued with power cable" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.issueNote").value("Issued with power cable"));

        // 6. Overdue report asOf 2026-05-10 -> 5 days overdue
        mockMvc.perform(get("/api/reports/overdue")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("asOf", "2026-05-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].reservationId").value(reservationId))
                .andExpect(jsonPath("$[0].daysOverdue").value(5));

        // Regular user cannot view overdue report -> 403
        mockMvc.perform(get("/api/reports/overdue")
                        .header("Authorization", "Bearer " + basicToken))
                .andExpect(status().isForbidden());

        // 7. Admin returns equipment -> RETURNED and updates item condition
        mockMvc.perform(patch("/api/reservations/" + reservationId + "/return")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "returnNote": "Minor wear",
                                  "condition": "WORN",
                                  "conditionDetails": {"case": "scratched"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.returnNote").value("Minor wear"));

        // 8. Equipment cannot be deleted because it has history -> 409
        mockMvc.perform(delete("/api/equipment/" + standardItemId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 9. History endpoints show the returned entry
        mockMvc.perform(get("/api/equipment/" + standardItemId + "/history")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("RETURNED"))
                .andExpect(jsonPath("$[0].archived").value(false));

        mockMvc.perform(get("/api/users/" + basicUserId + "/history")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void cancelAndReject_archiveReservationsAndFreeSlot() throws Exception {
        // Basic user creates reservation and cancels it
        MvcResult res1 = mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + basicToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "2026-08-01",
                                  "endDate": "2026-08-03"
                                }
                                """.formatted(standardItemId)))
                .andExpect(status().isCreated())
                .andReturn();

        Long id1 = objectMapper.readTree(res1.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(patch("/api/reservations/" + id1 + "/cancel")
                        .header("Authorization", "Bearer " + basicToken))
                .andExpect(status().isOk());

        // Same slot is now free for another reservation, which admin rejects
        MvcResult res2 = mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + basicToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "2026-08-01",
                                  "endDate": "2026-08-03"
                                }
                                """.formatted(standardItemId)))
                .andExpect(status().isCreated())
                .andReturn();

        Long id2 = objectMapper.readTree(res2.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(patch("/api/reservations/" + id2 + "/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Scheduled maintenance" }
                                """))
                .andExpect(status().isOk());

        // Both appear in user's archived reservations
        mockMvc.perform(get("/api/reservations/my/archive")
                        .header("Authorization", "Bearer " + basicToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void clearanceAndLongTermRules_enforcedOverHttp() throws Exception {
        // Basic user cannot reserve specialist item -> 409
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + basicToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "2026-09-01",
                                  "endDate": "2026-09-03"
                                }
                                """.formatted(specialistItemId)))
                .andExpect(status().isConflict());

        // Basic user cannot make long-term reservation -> 403
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + basicToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "2026-09-01",
                                  "endDate": "2026-11-01",
                                  "longTerm": true,
                                  "purpose": "Thesis"
                                }
                                """.formatted(standardItemId)))
                .andExpect(status().isForbidden());

        // Advanced user can make long-term reservation with purpose -> 201
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + advancedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemId": %d,
                                  "startDate": "2026-09-01",
                                  "endDate": "2026-11-01",
                                  "longTerm": true,
                                  "purpose": "Grant NCN 2026"
                                }
                                """.formatted(standardItemId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.longTerm").value(true))
                .andExpect(jsonPath("$.purpose").value("Grant NCN 2026"));
    }
}
