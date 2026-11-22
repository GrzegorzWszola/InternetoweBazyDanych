package com.backend.services;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.backend.api.model.EquipmentConditionRequest;
import com.backend.api.model.EquipmentItemRequest;
import com.backend.api.model.EquipmentModelResponse;
import com.backend.api.model.EquipmentPage;
import com.backend.api.model.EquipmentRequest;
import com.backend.api.model.EquipmentResponse;
import com.backend.entities.AppUser;
import com.backend.entities.Category;
import com.backend.entities.Department;
import com.backend.entities.EquipmentItem;
import com.backend.entities.EquipmentModel;
import com.backend.entities.EquipmentStatus;
import com.backend.entities.HazardClass;
import com.backend.entities.ItemCondition;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.CategoryRepository;
import com.backend.repositories.DepartmentRepository;
import com.backend.repositories.EquipmentItemRepository;
import com.backend.repositories.EquipmentModelRepository;
import com.backend.repositories.HazardClassRepository;
import com.backend.repositories.ReservationArchiveRepository;
import com.backend.repositories.ReservationRepository;

@Service
public class EquipmentService {

    private final EquipmentModelRepository equipmentModelRepository;
    private final EquipmentItemRepository equipmentItemRepository;
    private final CategoryRepository categoryRepository;
    private final DepartmentRepository departmentRepository;
    private final HazardClassRepository hazardClassRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationArchiveRepository reservationArchiveRepository;
    private final AppUserRepository userRepository;

    public EquipmentService(EquipmentModelRepository equipmentModelRepository,
                            EquipmentItemRepository equipmentItemRepository,
                            CategoryRepository categoryRepository,
                            DepartmentRepository departmentRepository,
                            HazardClassRepository hazardClassRepository,
                            ReservationRepository reservationRepository,
                            ReservationArchiveRepository reservationArchiveRepository,
                            AppUserRepository userRepository) {
        this.equipmentModelRepository = equipmentModelRepository;
        this.equipmentItemRepository = equipmentItemRepository;
        this.categoryRepository = categoryRepository;
        this.departmentRepository = departmentRepository;
        this.hazardClassRepository = hazardClassRepository;
        this.reservationRepository = reservationRepository;
        this.reservationArchiveRepository = reservationArchiveRepository;
        this.userRepository = userRepository;
    }

    // ---- Equipment Items (physical units) ----

    @Transactional(readOnly = true)
    public EquipmentPage listEquipment(Long categoryId, Long departmentId, Long hazardClassId,
                                       String q, Integer page, Integer size) {
        int pageIndex = (page != null && page >= 0) ? page : 0;
        int pageSize  = (size != null && size > 0)  ? size : 20;

        Specification<EquipmentItem> spec = (root, query, cb) -> cb.conjunction();

        // Retired units are kept for the lending history, but only admins see them in the catalog
        if (!isCurrentUserAdmin()) {
            spec = spec.and((root, query, cb) -> cb.notEqual(root.get("status"), EquipmentStatus.RETIRED));
        }

        if (categoryId != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("model").get("category").get("id"), categoryId));
        }
        if (departmentId != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("model").get("department").get("id"), departmentId));
        }
        if (hazardClassId != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("model").get("hazardClass").get("id"), hazardClassId));
        }
        if (q != null && !q.trim().isEmpty()) {
            String pattern = "%" + q.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("model").get("name")), pattern),
                    cb.like(cb.lower(root.get("inventoryNumber")), pattern),
                    cb.like(cb.lower(root.get("serialNumber")), pattern)
            ));
        }

        Pageable pageable = PageRequest.of(pageIndex, pageSize);
        Page<EquipmentItem> itemPage = equipmentItemRepository.findAll(spec, pageable);

        List<EquipmentResponse> content = itemPage.getContent().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());

        return new EquipmentPage()
                .content(content)
                .page(itemPage.getNumber())
                .size(itemPage.getSize())
                .totalElements(itemPage.getTotalElements())
                .totalPages(itemPage.getTotalPages());
    }

    @Transactional(readOnly = true)
    public EquipmentResponse getEquipment(Long id) {
        EquipmentItem item = equipmentItemRepository.findById(id)
                .filter(i -> i.getStatus() != EquipmentStatus.RETIRED || isCurrentUserAdmin())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + id));
        return mapToResponse(item);
    }

    @Transactional
    public EquipmentResponse createEquipment(EquipmentRequest request) {
        checkAdminRole();

        if (request == null || request.getCategoryId() == null || request.getDepartmentId() == null ||
                request.getName() == null || request.getInventoryNumber() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Required fields are missing");
        }

        if (equipmentItemRepository.existsByInventoryNumber(request.getInventoryNumber())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory number already exists: " + request.getInventoryNumber());
        }

        String serialNumber = resolveSerialNumber(request.getSerialNumber(), request.getInventoryNumber());
        if (equipmentItemRepository.existsBySerialNumber(serialNumber)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Serial number already exists: " + serialNumber);
        }

        Category category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category not found with id: " + request.getCategoryId()));

        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Department not found with id: " + request.getDepartmentId()));

        HazardClass hazardClass = null;
        if (request.getHazardClassId() != null) {
            hazardClass = hazardClassRepository.findById(request.getHazardClassId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hazard class not found with id: " + request.getHazardClassId()));
        }

        // A new model (specification) with its first physical unit.
        // Further units of the same model are added via POST /api/equipment-items.
        EquipmentModel model = new EquipmentModel();
        model.setName(request.getName());
        model.setDescription(request.getDescription());
        model.setCategory(category);
        model.setDepartment(department);
        model.setHazardClass(hazardClass);
        model.setSpecs(request.getSpecs());
        model = equipmentModelRepository.save(model);

        // Create EquipmentItem
        EquipmentItem item = new EquipmentItem();
        item.setModel(model);
        item.setInventoryNumber(request.getInventoryNumber());
        item.setSerialNumber(serialNumber);
        if (request.getStatus() != null) {
            item.setStatus(EquipmentStatus.valueOf(request.getStatus().getValue()));
        } else {
            item.setStatus(EquipmentStatus.AVAILABLE);
        }
        item.setCondition(request.getCondition() != null ? toEntityCondition(request.getCondition()) : ItemCondition.GOOD);
        item.setConditionDetails(emptyToNull(request.getConditionDetails()));

        EquipmentItem saved = equipmentItemRepository.save(item);
        return mapToResponse(saved);
    }

    @Transactional
    public EquipmentResponse updateEquipment(Long id, EquipmentRequest request) {
        checkAdminRole();

        if (request == null || request.getCategoryId() == null || request.getDepartmentId() == null ||
                request.getName() == null || request.getInventoryNumber() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Required fields are missing");
        }

        EquipmentItem item = equipmentItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + id));

        if (equipmentItemRepository.existsByInventoryNumberAndIdNot(request.getInventoryNumber(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory number already exists: " + request.getInventoryNumber());
        }

        if (request.getSerialNumber() != null && !request.getSerialNumber().isBlank()
                && equipmentItemRepository.existsBySerialNumberAndIdNot(request.getSerialNumber().trim(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Serial number already exists: " + request.getSerialNumber());
        }

        Category category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category not found with id: " + request.getCategoryId()));

        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Department not found with id: " + request.getDepartmentId()));

        HazardClass hazardClass = null;
        if (request.getHazardClassId() != null) {
            hazardClass = hazardClassRepository.findById(request.getHazardClassId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hazard class not found with id: " + request.getHazardClassId()));
        }

        EquipmentModel model = item.getModel();
        model.setName(request.getName());
        model.setDescription(request.getDescription());
        model.setCategory(category);
        model.setDepartment(department);
        model.setHazardClass(hazardClass);
        model.setSpecs(request.getSpecs());
        equipmentModelRepository.save(model);

        item.setInventoryNumber(request.getInventoryNumber());
        if (request.getSerialNumber() != null && !request.getSerialNumber().isBlank()) {
            item.setSerialNumber(request.getSerialNumber().trim());
        }
        if (request.getStatus() != null) {
            item.setStatus(EquipmentStatus.valueOf(request.getStatus().getValue()));
        }
        if (request.getCondition() != null) {
            item.setCondition(toEntityCondition(request.getCondition()));
            item.setConditionDetails(emptyToNull(request.getConditionDetails()));
        }

        EquipmentItem updated = equipmentItemRepository.save(item);
        return mapToResponse(updated);
    }

    @Transactional
    public void deleteEquipment(Long id) {
        checkAdminRole();

        EquipmentItem item = equipmentItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + id));

        if (reservationRepository.existsByItemId(id) || reservationArchiveRepository.existsByItemId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Equipment item has reservation history and cannot be deleted; set its status to RETIRED instead");
        }

        // Remove the unit; the model (specification) is removed only when it has no units left.
        EquipmentModel model = item.getModel();
        model.getItems().remove(item);
        if (model.getItems().isEmpty()) {
            equipmentModelRepository.delete(model);
        } else {
            equipmentModelRepository.save(model);
        }
    }

    // ---- Condition of a unit ----

    @Transactional
    public EquipmentResponse updateCondition(Long id, EquipmentConditionRequest request) {
        checkAdminRole();

        if (request == null || request.getCondition() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Condition is required");
        }

        EquipmentItem item = equipmentItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment item not found with id: " + id));

        item.setCondition(toEntityCondition(request.getCondition()));
        item.setConditionDetails(emptyToNull(request.getConditionDetails()));
        return mapToResponse(equipmentItemRepository.save(item));
    }

    // ---- Equipment models (specification) and units ----

    @Transactional(readOnly = true)
    public List<EquipmentModelResponse> listModels() {
        return equipmentModelRepository.findAll().stream()
                .map(this::mapToModelResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public EquipmentResponse createItem(EquipmentItemRequest request) {
        checkAdminRole();

        if (request == null || request.getModelId() == null || request.getInventoryNumber() == null
                || request.getSerialNumber() == null || request.getSerialNumber().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Model ID, serial number and inventory number are required");
        }

        EquipmentModel model = equipmentModelRepository.findById(request.getModelId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment model not found with id: " + request.getModelId()));

        if (equipmentItemRepository.existsByInventoryNumber(request.getInventoryNumber())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory number already exists: " + request.getInventoryNumber());
        }
        String serialNumber = request.getSerialNumber().trim();
        if (equipmentItemRepository.existsBySerialNumber(serialNumber)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Serial number already exists: " + serialNumber);
        }

        EquipmentItem item = new EquipmentItem();
        item.setModel(model);
        item.setInventoryNumber(request.getInventoryNumber());
        item.setSerialNumber(serialNumber);
        item.setStatus(request.getStatus() != null
                ? EquipmentStatus.valueOf(request.getStatus().getValue())
                : EquipmentStatus.AVAILABLE);
        item.setCondition(request.getCondition() != null ? toEntityCondition(request.getCondition()) : ItemCondition.GOOD);
        item.setConditionDetails(emptyToNull(request.getConditionDetails()));

        return mapToResponse(equipmentItemRepository.save(item));
    }

    private static String resolveSerialNumber(String serialNumber, String inventoryNumber) {
        return (serialNumber != null && !serialNumber.isBlank()) ? serialNumber.trim() : inventoryNumber;
    }

    private static ItemCondition toEntityCondition(com.backend.api.model.ItemCondition condition) {
        return ItemCondition.valueOf(condition.getValue());
    }

    private static Map<String, Object> emptyToNull(Map<String, Object> map) {
        return (map == null || map.isEmpty()) ? null : map;
    }

    /** true for a logged-in ADMIN; false for other users and anonymous requests */
    private boolean isCurrentUserAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            return false;
        }
        return userRepository.findByEmail(auth.getName())
                .map(user -> user.getRole() == Role.ADMIN)
                .orElse(false);
    }

    private void checkAdminRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        AppUser user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
        if (user.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins are allowed to perform this operation");
        }
    }

    public EquipmentResponse mapToResponse(EquipmentItem item) {
        EquipmentResponse response = new EquipmentResponse();
        response.setId(item.getId());
        EquipmentModel model = item.getModel();
        if (model != null) {
            if (model.getCategory() != null) {
                response.setCategoryId(model.getCategory().getId());
                response.setCategoryName(model.getCategory().getName());
            }
            if (model.getDepartment() != null) {
                response.setDepartmentId(model.getDepartment().getId());
                response.setDepartmentName(model.getDepartment().getName());
            }
            if (model.getHazardClass() != null) {
                response.setHazardClassId(model.getHazardClass().getId());
                response.setHazardClassName(model.getHazardClass().getName());
                if (model.getHazardClass().getRequiredLevel() != null) {
                    response.setHazardRequiredLevel(com.backend.api.model.ClearanceLevel.fromValue(
                            model.getHazardClass().getRequiredLevel().name()));
                }
            }
            response.setName(model.getName());
            response.setDescription(model.getDescription());
            response.setSpecs(model.getSpecs());
        }
        if (model != null) {
            response.setModelId(model.getId());
        }
        response.setInventoryNumber(item.getInventoryNumber());
        response.setSerialNumber(item.getSerialNumber());
        if (item.getStatus() != null) {
            response.setStatus(com.backend.api.model.EquipmentStatus.fromValue(item.getStatus().name()));
        }
        if (item.getCondition() != null) {
            response.setCondition(com.backend.api.model.ItemCondition.fromValue(item.getCondition().name()));
        }
        response.setConditionDetails(item.getConditionDetails());
        return response;
    }

    private EquipmentModelResponse mapToModelResponse(EquipmentModel model) {
        EquipmentModelResponse response = new EquipmentModelResponse();
        response.setId(model.getId());
        if (model.getCategory() != null) {
            response.setCategoryId(model.getCategory().getId());
            response.setCategoryName(model.getCategory().getName());
        }
        if (model.getDepartment() != null) {
            response.setDepartmentId(model.getDepartment().getId());
            response.setDepartmentName(model.getDepartment().getName());
        }
        if (model.getHazardClass() != null) {
            response.setHazardClassId(model.getHazardClass().getId());
            response.setHazardClassName(model.getHazardClass().getName());
        }
        response.setName(model.getName());
        response.setDescription(model.getDescription());
        response.setIsConsumable(model.isConsumable());
        response.setSpecs(model.getSpecs());
        return response;
    }
}
