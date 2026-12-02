package com.backend.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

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
import com.backend.entities.ClearanceLevel;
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
class AdminDictionaryAndUserIntegrationTest {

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
    private String userToken;
    private Long regularUserId;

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

        AppUser admin = new AppUser();
        admin.setFirstName("Admin");
        admin.setLastName("User");
        admin.setEmail("admin@example.com");
        admin.setPasswordHash(passwordEncoder.encode("password123"));
        admin.setRole(Role.ADMIN);
        admin.setClearanceLevel(ClearanceLevel.SPECIALIST);
        admin = userRepository.save(admin);

        AppUser user = new AppUser();
        user.setFirstName("Jan");
        user.setLastName("Kowalski");
        user.setEmail("user@example.com");
        user.setPasswordHash(passwordEncoder.encode("password123"));
        user.setRole(Role.USER);
        user.setClearanceLevel(ClearanceLevel.BASIC);
        user = userRepository.save(user);
        regularUserId = user.getId();

        adminToken = jwtService.generateToken(admin, Instant.now().plusSeconds(3600));
        userToken = jwtService.generateToken(user, Instant.now().plusSeconds(3600));
    }

    @Test
    void dictionariesCrud_adminOnlyAndConflictWhenInUse() throws Exception {
        // Category CRUD
        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Cameras" }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        Long catId = objectMapper.readTree(catRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/categories/" + catId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Digital Cameras" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Digital Cameras"));

        // Department CRUD
        MvcResult deptRes = mockMvc.perform(post("/api/departments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Optics", "location": "Room 12" }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        Long deptId = objectMapper.readTree(deptRes.getResponse().getContentAsString()).get("id").asLong();

        // Hazard class CRUD
        MvcResult hcRes = mockMvc.perform(post("/api/hazard-classes")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Class 3B Laser",
                                  "requiredLevel": "ADVANCED",
                                  "safetyInstructions": "Wear eye protection"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        Long hcId = objectMapper.readTree(hcRes.getResponse().getContentAsString()).get("id").asLong();

        // Create equipment referencing all three
        mockMvc.perform(post("/api/equipment")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Laser Camera",
                                  "categoryId": %d,
                                  "departmentId": %d,
                                  "hazardClassId": %d,
                                  "inventoryNumber": "INV-LC-1"
                                }
                                """.formatted(catId, deptId, hcId)))
                .andExpect(status().isCreated());

        // Deleting referenced category/department/hazardClass -> 409 Conflict
        mockMvc.perform(delete("/api/categories/" + catId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/departments/" + deptId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/hazard-classes/" + hcId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void userManagement_roleAndClearanceUpdates() throws Exception {
        // User cannot change role/clearance -> 403
        mockMvc.perform(patch("/api/users/" + regularUserId + "/role")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "role": "ADMIN" }
                                """))
                .andExpect(status().isForbidden());

        // Admin updates clearance -> 200
        mockMvc.perform(patch("/api/users/" + regularUserId + "/clearance")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "clearanceLevel": "ADVANCED" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clearanceLevel").value("ADVANCED"));

        // Admin updates role -> 200
        mockMvc.perform(patch("/api/users/" + regularUserId + "/role")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "role": "ADMIN" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // List & get user
        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/users/" + regularUserId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("user@example.com"));
    }
}
