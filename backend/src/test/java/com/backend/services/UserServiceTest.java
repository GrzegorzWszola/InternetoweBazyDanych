package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.backend.api.model.ChangeRoleRequest;
import com.backend.api.model.UserResponse;
import com.backend.api.model.UserRole;
import com.backend.entities.AppUser;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.Role;
import com.backend.repositories.AppUserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private AppUserRepository userRepository;

    @InjectMocks
    private UserService userService;

    private AppUser admin;
    private AppUser target;

    @BeforeEach
    void setUp() {
        admin = new AppUser();
        admin.setId(1L);
        admin.setEmail("admin@example.com");
        admin.setRole(Role.ADMIN);
        admin.setClearanceLevel(ClearanceLevel.SPECIALIST);

        target = new AppUser();
        target.setId(2L);
        target.setFirstName("Jan");
        target.setLastName("Kowalski");
        target.setEmail("jan@example.com");
        target.setRole(Role.USER);
        target.setClearanceLevel(ClearanceLevel.BASIC);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void changeUserRole_asAdmin_updatesRole() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin.getEmail(), null, List.of()));
        when(userRepository.findByEmail(admin.getEmail())).thenReturn(Optional.of(admin));
        when(userRepository.findById(2L)).thenReturn(Optional.of(target));
        when(userRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse res = userService.changeUserRole(2L, new ChangeRoleRequest().role(UserRole.ADMIN));

        assertThat(res.getRole()).isEqualTo(UserRole.ADMIN);
    }
}
