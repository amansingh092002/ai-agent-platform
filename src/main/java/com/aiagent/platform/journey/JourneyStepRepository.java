package com.aiagent.platform.journey;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JourneyStepRepository extends JpaRepository<JourneyStep, UUID> {

    List<JourneyStep> findByJourneyIdOrderByStepOrderAsc(UUID journeyId);

    @Modifying
    @Query("delete from JourneyStep s where s.journeyId = :journeyId")
    void deleteByJourneyId(@Param("journeyId") UUID journeyId);
}
