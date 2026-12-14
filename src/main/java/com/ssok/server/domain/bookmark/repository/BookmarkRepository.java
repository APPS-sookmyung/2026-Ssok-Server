package com.ssok.server.domain.bookmark.repository;

import com.ssok.server.domain.bookmark.entity.Bookmark;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookmarkRepository extends JpaRepository<Bookmark, Long> {

    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findAllBySpaceIdAndLibraryId(Long spaceId, Long libraryId, Pageable pageable);
    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findAllBySpaceIdAndLibraryIsNull(Long spaceId, Pageable pageable);
    long countByLibraryId(Long libraryId);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update Bookmark b set b.library = null where b.library.id = :libraryId")
    int unlinkLibrary(@org.springframework.data.repository.query.Param("libraryId") Long libraryId);

    interface LibraryCount {
        Long getLibraryId();
        long getBookmarkCount();
    }

    @org.springframework.data.jpa.repository.Query("select b.library.id as libraryId, count(b) as bookmarkCount from Bookmark b where b.space.id = :spaceId and b.library is not null group by b.library.id")
    List<LibraryCount> countByLibrariesInSpace(@org.springframework.data.repository.query.Param("spaceId") Long spaceId);


    List<Bookmark> findAllByIdInAndSpaceIdIn(List<Long> ids, List<Long> spaceIds);
    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findBySpaceIdInAndTagsContaining(List<Long> spaceIds, String tag, Pageable pageable);

    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findAllBySpaceId(Long spaceId, Pageable pageable);

    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findBySpaceIdIn(Collection<Long> spaceIds, Pageable pageable);

    long countBySpaceId(Long spaceId);

    List<Bookmark> findAllBySpaceIdIn(Collection<Long> spaceIds);

    @EntityGraph(attributePaths = "space")
    List<Bookmark> findWithSpaceByIdIn(Collection<Long> ids);

    @Query("select b.url from Bookmark b where b.space.id = :spaceId and b.url in :urls")
    List<String> findExistingUrls(@Param("spaceId") Long spaceId, @Param("urls") Collection<String> urls);

    @EntityGraph(attributePaths = "space")
    List<Bookmark> findByUrlInAndSpaceIdInOrderByIdDesc(Collection<String> urls, Collection<Long> spaceIds);

    @EntityGraph(attributePaths = {"space", "savedBy", "file"})
    Page<Bookmark> findByTagsContainingAndSpaceIdIn(String tag, Collection<Long> spaceIds, Pageable pageable);

    @Query("select b.space.id from Bookmark b where b.id = :id")
    Optional<Long> findSpaceIdById(@Param("id") Long id);

    @Query("select b.id from Bookmark b where b.space.id = :spaceId")
    List<Long> findIdsBySpaceId(@Param("spaceId") Long spaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bookmark b where b.id = :id")
    Optional<Bookmark> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Bookmark b set b.analysisStatus = com.ssok.server.domain.bookmark.entity.AnalysisStatus.FAILED
            where b.analysisStatus = com.ssok.server.domain.bookmark.entity.AnalysisStatus.PENDING
              and b.analysisRequestedAt < :threshold
            """)
    int failPendingRequestedBefore(@Param("threshold") LocalDateTime threshold);
}
