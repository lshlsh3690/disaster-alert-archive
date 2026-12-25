package com.disaster.alert.alertapi.domain.news.repository;

import com.disaster.alert.alertapi.domain.news.model.EventNewsSearch;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventNewsSearchRepository extends JpaRepository<EventNewsSearch, Long> {
}
