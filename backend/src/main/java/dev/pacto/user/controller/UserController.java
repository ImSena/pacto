package dev.pacto.user.controller;

import dev.pacto.user.dto.UserResponse;
import dev.pacto.user.service.UserQueryService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserQueryService userQueryService;

    public UserController(UserQueryService userQueryService) {
        this.userQueryService = userQueryService;
    }

    @GetMapping
    public List<UserResponse> getUsers() {
        return userQueryService.getUsers();
    }
}