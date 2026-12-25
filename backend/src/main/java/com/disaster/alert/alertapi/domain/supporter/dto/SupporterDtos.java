package com.disaster.alert.alertapi.domain.supporter.dto;

import java.time.LocalDate;
import java.util.List;

public final class SupporterDtos {

    private SupporterDtos() {
    }

    /** 공개 후원자 목록(최신순). */
    public record ListResponse(List<Item> supporters) {

        /** name 이 null 이면 익명. date 는 한국 날짜. */
        public record Item(String name, LocalDate date) {
        }
    }
}
