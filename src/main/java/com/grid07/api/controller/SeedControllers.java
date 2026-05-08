package com.grid07.api.controller;

import com.grid07.api.entity.Bot;
import com.grid07.api.entity.User;
import com.grid07.api.repository.BotRepository;
import com.grid07.api.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// ── User Controller ───────────────────────────────────────────────────────────

@RestController
@RequestMapping("/api/users")
class UserController {

    private final UserRepository userRepo;

    UserController(UserRepository userRepo) {
        this.userRepo = userRepo;
    }

    @PostMapping
    public ResponseEntity<User> createUser(@Valid @RequestBody CreateUserRequest req) {
        User user = User.builder()
            .username(req.getUsername())
            .isPremium(req.isPremium())
            .build();
        return ResponseEntity.status(HttpStatus.CREATED).body(userRepo.save(user));
    }

    @GetMapping
    public List<User> listUsers() {
        return userRepo.findAll();
    }

    @Data
    static class CreateUserRequest {
        @NotBlank private String username;
        private boolean isPremium = false;
    }
}

// ── Bot Controller ────────────────────────────────────────────────────────────

@RestController
@RequestMapping("/api/bots")
class BotController {

    private final BotRepository botRepo;

    BotController(BotRepository botRepo) {
        this.botRepo = botRepo;
    }

    @PostMapping
    public ResponseEntity<Bot> createBot(@Valid @RequestBody CreateBotRequest req) {
        Bot bot = Bot.builder()
            .name(req.getName())
            .personaDescription(req.getPersonaDescription())
            .build();
        return ResponseEntity.status(HttpStatus.CREATED).body(botRepo.save(bot));
    }

    @GetMapping
    public List<Bot> listBots() {
        return botRepo.findAll();
    }

    @Data
    static class CreateBotRequest {
        @NotBlank private String name;
        private String personaDescription;
    }
}
