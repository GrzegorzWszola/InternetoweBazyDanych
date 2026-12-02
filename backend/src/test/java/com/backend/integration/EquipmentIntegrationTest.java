package com.backend.integration;

import static org.hamcrest.Matchers.hasSize;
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
import com.backend.entities.Category;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.Department;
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
class EquipmentIntegrationTest {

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
    private Long categoryId;
    private Long departmentId;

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

        adminToken = jwtService.generateToken(admin, Instant.now().plusSeconds(3600));
        userToken = jwtService.generateToken(user, Instant.now().plusSeconds(3600));

        Category cat = new Category();
        cat.setName("Laptops");
        categoryId = categoryRepository.save(cat).getId();

        Department dept = new Department();
        dept.setName("Computer Science");
        dept.setLocation("Building A");
        departmentId = departmentRepository.save(dept).getId();
    }

    @Test
    void equipmentCrudSearchAndRetiredVisibility() throws Exception {
        // Regular user cannot create equipment -> 403
        String createBody = """
                {
                  "name": "Dell XPS 15",
                  "description": "Developer laptop",
                  "categoryId": %d,
                  "departmentId": %d,
                  "inventoryNumber": "INV-1001",
                  "serialNumber": "SN-1001",
                  "specs": {"ram": "32GB"}
                }
                """.formatted(categoryId, departmentId);

        mockMvc.perform(post("/api/equipment")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden());

        // Admin creates equipment -> 201
        MvcResult createRes = mockMvc.perform(post("/api/equipment")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Dell XPS 15"))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.specs.ram").value("32GB"))
                .andReturn();

        Long itemId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asLong();
        Long modelId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("modelId").asLong();

        // Add second unit to same model -> 201
        String addUnitBody = """
                {
                  "modelId": %d,
                  "inventoryNumber": "INV-1002",
                  "serialNumber": "SN-1002",
                  "status": "RETIRED"
                }
                """.formatted(modelId);

        MvcResult unitRes = mockMvc.perform(post("/api/equipment-items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addUnitBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RETIRED"))
                .andReturn();

        Long retiredItemId = objectMapper.readTree(unitRes.getResponse().getContentAsString()).get("id").asLong();

        // User sees only 1 AVAILABLE item; Admin sees both (2)
        mockMvc.perform(get("/api/equipment")
                        .header("Authorization", "Bearer " + userToken)
                        .param("q", "Dell"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(itemId));

        mockMvc.perform(get("/api/equipment")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("categoryId", categoryId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)));

        // Retired item hidden from user on GET /api/equipment/{id} -> 404
        mockMvc.perform(get("/api/equipment/" + retiredItemId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isNotFound());

        // Visible to admin -> 200
        mockMvc.perform(get("/api/equipment/" + retiredItemId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Update condition -> 200
        mockMvc.perform(patch("/api/equipment/" + itemId + "/condition")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "condition": "WORN",
                                  "conditionDetails": {"battery": "80%"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.condition").value("WORN"))
                .andExpect(jsonPath("$.conditionDetails.battery").value("80%"));

        // Update equipment -> 200
        mockMvc.perform(put("/api/equipment/" + itemId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Dell XPS 15 Updated",
                                  "categoryId": %d,
                                  "departmentId": %d,
                                  "inventoryNumber": "INV-1001",
                                  "serialNumber": "SN-1001"
                                }
                                """.formatted(categoryId, departmentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Dell XPS 15 Updated"));

        // Availability check -> available=true for AVAILABLE item, false for RETIRED
        mockMvc.perform(get("/api/equipment/" + itemId + "/availability")
                        .header("Authorization", "Bearer " + userToken)
                        .param("from", "2026-07-01")
                        .param("to", "2026-07-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));

        mockMvc.perform(get("/api/equipment/" + retiredItemId + "/availability")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("from", "2026-07-01")
                        .param("to", "2026-07-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));

        // Delete retired item -> 204
        mockMvc.perform(delete("/api/equipment/" + retiredItemId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }
}
