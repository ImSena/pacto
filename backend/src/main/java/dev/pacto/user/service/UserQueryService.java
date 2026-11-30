package dev.pacto.user.service;

import dev.pacto.user.dto.UserResponse;
import dev.pacto.user.repository.UserRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class UserQueryService {

    private final UserRepository userRepository;

    public UserQueryService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public List<UserResponse> getUsers() {
        return userRepository
                .findAllByOrderByDisplayNameAscIdAsc()
                .stream()
                .map(user -> new UserResponse(
                        user.getId(),
                        user.getDisplayName()))
                .toList();
    }
}