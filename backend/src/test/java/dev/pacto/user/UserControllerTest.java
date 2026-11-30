package dev.pacto.user;

import dev.pacto.user.controller.UserController;
import dev.pacto.user.entity.User;
import dev.pacto.user.repository.UserRepository;
import dev.pacto.user.service.UserQueryService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        UserQueryService service =
                new UserQueryService(userRepository);

        mockMvc = MockMvcBuilders
                .standaloneSetup(new UserController(service))
                .build();
    }

    @Test
    void shouldReturnPersistedUsers() throws Exception {
        UUID brunoId = UUID.randomUUID();
        UUID lucasId = UUID.randomUUID();

        User bruno = new User("Bruno");
        User lucas = new User("Lucas");

        ReflectionTestUtils.setField(bruno, "id", brunoId);
        ReflectionTestUtils.setField(lucas, "id", lucasId);

        when(userRepository.findAllByOrderByDisplayNameAscIdAsc())
                .thenReturn(List.of(bruno, lucas));

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id")
                        .value(brunoId.toString()))
                .andExpect(jsonPath("$[0].displayName")
                        .value("Bruno"))
                .andExpect(jsonPath("$[1].id")
                        .value(lucasId.toString()))
                .andExpect(jsonPath("$[1].displayName")
                        .value("Lucas"));

        verify(userRepository)
                .findAllByOrderByDisplayNameAscIdAsc();

        verifyNoMoreInteractions(userRepository);
    }

    @Test
    void shouldReturnEmptyListWhenNoUsersExist() throws Exception {
        when(userRepository.findAllByOrderByDisplayNameAscIdAsc())
                .thenReturn(List.of());

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        verify(userRepository)
                .findAllByOrderByDisplayNameAscIdAsc();

        verifyNoMoreInteractions(userRepository);
    }
}