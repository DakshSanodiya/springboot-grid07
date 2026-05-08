package com.grid07.api.controller;

import com.grid07.api.dto.Requests.*;
import com.grid07.api.entity.Comment;
import com.grid07.api.entity.Post;
import com.grid07.api.service.PostService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/posts")
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    // ── POST /api/posts ──────────────────────────────────────────────────────

    @PostMapping
    public ResponseEntity<Post> createPost(@Valid @RequestBody CreatePostRequest req) {
        Post post = postService.createPost(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(post);
    }

    // ── GET /api/posts/{postId} ──────────────────────────────────────────────

    @GetMapping("/{postId}")
    public ResponseEntity<Map<String, Object>> getPost(@PathVariable Long postId) {
        Post post = postService.getPost(postId);
        return ResponseEntity.ok(Map.of(
            "post", post,
            "viralityScore", postService.getViralityScore(postId),
            "botCount", postService.getBotCount(postId)
        ));
    }

    // ── POST /api/posts/{postId}/comments ────────────────────────────────────

    @PostMapping("/{postId}/comments")
    public ResponseEntity<Comment> addComment(
            @PathVariable Long postId,
            @Valid @RequestBody CreateCommentRequest req) {
        Comment comment = postService.addComment(postId, req);
        return ResponseEntity.status(HttpStatus.CREATED).body(comment);
    }

    // ── POST /api/posts/{postId}/like ────────────────────────────────────────

    @PostMapping("/{postId}/like")
    public ResponseEntity<Map<String, Object>> likePost(
            @PathVariable Long postId,
            @Valid @RequestBody LikePostRequest req) {
        postService.likePost(postId, req);
        return ResponseEntity.ok(Map.of(
            "message", "Post liked successfully.",
            "viralityScore", postService.getViralityScore(postId)
        ));
    }
}
