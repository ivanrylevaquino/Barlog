package com.barlog.barlog_back.video;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VideoClipRepository extends JpaRepository<VideoClip, UUID> {

    Optional<VideoClip> findBySet_SetId(UUID setId);

    @EntityGraph(attributePaths = {"set"})
    List<VideoClip> findBySet_Session_User_UserId(UUID userId);

    List<VideoClip> findBySet_SetIdIn(Collection<UUID> setIds);

    /** Which of these storage keys a video record still points to. */
    @Query("select c.storageKey from VideoClip c where c.storageKey in :keys")
    List<String> findStorageKeysIn(@Param("keys") Collection<String> keys);

    Optional<VideoClip> findByVideoIdAndSet_Session_User_UserId(UUID videoId, UUID userId);
}
