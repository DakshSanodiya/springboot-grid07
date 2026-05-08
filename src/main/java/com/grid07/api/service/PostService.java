package com.grid07.api.service;

import com.grid07.api.dto.Requests.*;
import com.grid07.api.entity.*;
import com.grid07.api.exception.GuardrailException;
import com.grid07.api.exception.ResourceNotFoundException;
import com.grid07.api.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * PostService orchestrates the three-phase flow for every write operation:
 *
 *   Phase A: Validate Redis guardrails (GuardrailService)
 *   Phase B: Commit to PostgreSQL (repositories)
 *   Phase C: Update Redis scores and notification queue
 *
 * If phase B fails, we roll back both the JPA transaction AND any Redis
 * reservations made in phase A so that Redis and Postgres stay in sync.
 *
 * Statelessness guarantee: NO instance variables other than injected beans.
 */
@Service
public class PostService {

    private final PostRepository postRepo;
    private final CommentRepository commentRepo;
    private final PostLikeRepository likeRepo;
    private final BotRepository botRepo;
    private final UserRepository userRepo;
    private final GuardrailService guardrail;
    private final ViralityService virality;
    private final NotificationService notification;

    public PostService(PostRepository postRepo, CommentRepository commentRepo,
                       PostLikeRepository likeRepo, BotRepository botRepo,
                       UserRepository userRepo, GuardrailService guardrail,
                       ViralityService virality, NotificationService notification) {
        this.postRepo = postRepo;
        this.commentRepo = commentRepo;
        this.likeRepo = likeRepo;
        this.botRepo = botRepo;
        this.userRepo = userRepo;
        this.guardrail = guardrail;
        this.virality = virality;
        this.notification = notification;
    }

    // ── Create Post ──────────────────────────────────────────────────────────

    @Transactional
    public Post createPost(CreatePostRequest req) {
        Post post = Post.builder()
            .authorId(req.getAuthorId())
            .authorType(req.getAuthorType())
            .content(req.getContent())
            .build();
        return postRepo.save(post);
    }

    // ── Add Comment ──────────────────────────────────────────────────────────

    /**
     * Adds a comment with full guardrail enforcement for bot authors.
     *
     * Bot flow:
     *   1. Run all three Redis checks (throws 429 on any violation).
     *   2. Persist comment to Postgres.
     *   3. Update virality score (+1).
     *   4. Trigger notification for the post owner.
     *
     * Human flow:
     *   1. Persist comment.
     *   2. Update virality score (+50).
     */
    @Transactional
    public Comment addComment(Long postId, CreateCommentRequest req) {
        Post post = postRepo.findById(postId)
            .orElseThrow(() -> new ResourceNotFoundException("Post not found: " + postId));

        if (req.getAuthorType() == Post.AuthorType.BOT) {
            addBotComment(post, req);
        }

        Comment comment = Comment.builder()
            .postId(postId)
            .authorId(req.getAuthorId())
            .authorType(req.getAuthorType())
            .content(req.getContent())
            .depthLevel(req.getDepthLevel())
            .parentCommentId(req.getParentCommentId())
            .build();

        Comment saved;
        try {
            saved = commentRepo.save(comment);
        } catch (Exception dbEx) {
            // DB write failed – roll back any Redis reservations
            if (req.getAuthorType() == Post.AuthorType.BOT) {
                guardrail.rollbackHorizontalCap(postId);
                if (req.getHumanOwnerId() != null) {
                    guardrail.rollbackCooldown(req.getAuthorId(), req.getHumanOwnerId());
                }
            }
            throw dbEx;
        }

        // Update Redis scores (fire-and-forget style; virality is eventually consistent)
        if (req.getAuthorType() == Post.AuthorType.BOT) {
            virality.recordBotReply(postId);
            triggerBotNotification(req.getAuthorId(), post);
        } else {
            virality.recordHumanComment(postId);
        }

        return saved;
    }

    private void addBotComment(Post post, CreateCommentRequest req) {
        if (req.getHumanOwnerId() == null) {
            throw new IllegalArgumentException("humanOwnerId is required for bot comments.");
        }
        // All three checks run; any failure throws GuardrailException (429)
        guardrail.checkAndReserveForBotComment(
            post.getId(), req.getAuthorId(), req.getHumanOwnerId(), req.getDepthLevel()
        );
    }

    private void triggerBotNotification(Long botId, Post post) {
        // Resolve the human post-owner for the notification
        Long ownerId = post.getAuthorId();
        if (post.getAuthorType() != Post.AuthorType.USER) return;

        botRepo.findById(botId).ifPresent(bot ->
            notification.handleBotInteractionNotification(ownerId, bot.getName())
        );
    }

    // ── Like Post ────────────────────────────────────────────────────────────

    @Transactional
    public void likePost(Long postId, LikePostRequest req) {
        if (!postRepo.existsById(postId)) {
            throw new ResourceNotFoundException("Post not found: " + postId);
        }
        if (likeRepo.existsByPostIdAndUserId(postId, req.getUserId())) {
            throw new GuardrailException(HttpStatus.CONFLICT, "User already liked this post.");
        }
        PostLike like = PostLike.builder()
            .postId(postId)
            .userId(req.getUserId())
            .build();
        likeRepo.save(like);
        virality.recordHumanLike(postId);
    }

    // ── Read Helpers ─────────────────────────────────────────────────────────

    public Post getPost(Long postId) {
        return postRepo.findById(postId)
            .orElseThrow(() -> new ResourceNotFoundException("Post not found: " + postId));
    }

    public Long getViralityScore(Long postId) {
        return virality.getScore(postId);
    }

    public Long getBotCount(Long postId) {
        return guardrail.getBotCount(postId);
    }
}
