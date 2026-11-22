package com.backend.services;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.backend.api.model.CategoryRequest;
import com.backend.api.model.CategoryResponse;
import com.backend.entities.AppUser;
import com.backend.entities.Category;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;
import com.backend.repositories.CategoryRepository;
import com.backend.repositories.EquipmentModelRepository;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final AppUserRepository userRepository;

    public CategoryService(CategoryRepository categoryRepository,
                           EquipmentModelRepository equipmentModelRepository,
                           AppUserRepository userRepository) {
        this.categoryRepository = categoryRepository;
        this.equipmentModelRepository = equipmentModelRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> getAllCategories() {
        return categoryRepository.findAll().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public CategoryResponse getCategoryById(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found with id: " + id));
        return mapToResponse(category);
    }

    @Transactional
    public CategoryResponse createCategory(CategoryRequest request) {
        checkAdminRole();
        String name = requireName(request);
        if (categoryRepository.existsByName(name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists with name: " + name);
        }

        Category category = new Category();
        category.setName(name);
        Category saved = categoryRepository.save(category);
        return mapToResponse(saved);
    }

    @Transactional
    public CategoryResponse updateCategory(Long id, CategoryRequest request) {
        checkAdminRole();
        String name = requireName(request);
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found with id: " + id));

        if (categoryRepository.existsByNameAndIdNot(name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists with name: " + name);
        }

        category.setName(name);
        Category updated = categoryRepository.save(category);
        return mapToResponse(updated);
    }

    @Transactional
    public void deleteCategory(Long id) {
        checkAdminRole();
        if (!categoryRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found with id: " + id);
        }

        if (equipmentModelRepository.existsByCategoryId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category still contains equipment models and cannot be deleted");
        }

        categoryRepository.deleteById(id);
    }

    private static String requireName(CategoryRequest request) {
        String name = request != null && request.getName() != null ? request.getName().trim() : "";
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category name is required");
        }
        return name;
    }

    /** Categories are managed only by admins (F8); reading them stays open to every logged-in user. */
    private void checkAdminRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        AppUser user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
        if (user.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage categories");
        }
    }

    private CategoryResponse mapToResponse(Category category) {
        return new CategoryResponse()
                .id(category.getId())
                .name(category.getName());
    }
}
