package com.disaster.alert.alertapi.domain.community.dto;

import com.disaster.alert.alertapi.domain.community.model.CommunityPost;
import com.disaster.alert.alertapi.domain.community.model.CommunityPostCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.LocalDateTime;

public class CommunityDtos {
    @Getter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class CreateRequest {
        @NotNull private CommunityPostCategory category; // NOTICE or FREE
        @NotBlank @Size(max=120) private String title;
        @NotBlank @Size(max=4000) private String content;
    }

    @Getter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Response {
        private Long id;
        private CommunityPostCategory category;
        private Long authorId;
        private String authorNickname;
        private String title;
        private String content;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        /**
         * 글을 응답으로 바꾼다. 작성자 닉네임은 호출한 쪽이 넘긴다 — 탈퇴한 회원은 @Where 에 걸려 연관으로 불러올 수 없다.
         * <p>예: 탈퇴한 회원 7 의 글, null → authorId 7, authorNickname null(화면에는 "익명")
         */
        public static Response from(CommunityPost p, String authorNickname) {
            return Response.builder()
                    .id(p.getId())
                    .category(p.getCategory())
                    .authorId(p.getAuthor().getId())
                    .authorNickname(authorNickname)
                    .title(p.getTitle())
                    .content(p.getContent())
                    .createdAt(p.getCreatedAt())
                    .updatedAt(p.getUpdatedAt())
                    .build();
        }
    }
}


