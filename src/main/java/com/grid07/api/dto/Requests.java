package com.grid07.api.dto;

import com.grid07.api.entity.Post;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

// ── Request DTOs ──────────────────────────────────────────────────────────────

public class Requests {

    @Data
    public static class CreatePostRequest {
        @NotNull private Long authorId;
        @NotNull private Post.AuthorType authorType;
        @NotBlank private String content;
    }

    @Data
    public static class CreateCommentRequest {
        @NotNull  private Long authorId;
        @NotNull  private Post.AuthorType authorType;
        @NotBlank private String content;
        /** 0 = direct reply to post; N = nested reply */
        private int depthLevel = 0;
        private Long parentCommentId;
        /**
         * Required when authorType = BOT.
         * The ID of the human user whose post/comment is being replied to,
         * used to check the bot-human cooldown.
         */
        private Long humanOwnerId;
    }

    @Data
    public static class LikePostRequest {
        @NotNull private Long userId;
    }
}
