package com.ssok.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.ssok.server.domain.ai.client.AiServerClient;
import com.ssok.server.domain.ai.service.AiService;
import com.ssok.server.domain.bookmark.entity.Bookmark;
import com.ssok.server.domain.bookmark.repository.BookmarkRepository;
import com.ssok.server.domain.space.entity.*;
import com.ssok.server.domain.space.repository.*;
import com.ssok.server.domain.user.entity.User;
import com.ssok.server.domain.user.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class AnalysisConcurrencyTest {
    @Autowired AiService service;
    @Autowired com.ssok.server.domain.bookmark.service.BookmarkService bookmarkService;
    @Autowired UserRepository users;
    @Autowired SpaceRepository spaces;
    @Autowired SpaceMemberRepository members;
    @Autowired BookmarkRepository bookmarks;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean AiServerClient ai;

    @Test void simultaneousSharesCreateOnlyOneCopy() throws Exception {
        var tx = new TransactionTemplate(transactions);
        Long[] ids = tx.execute(status -> {
            var owner = users.save(User.builder().email(UUID.randomUUID() + "@share-race.test").name("owner").password("encoded").build());
            var source = spaces.save(Space.builder().name("source").type(SpaceType.PERSONAL).owner(owner).build());
            var target = spaces.save(Space.builder().name("target").type(SpaceType.TEAM).owner(owner).build());
            members.save(SpaceMember.builder().space(source).user(owner).role(SpaceRole.OWNER).build());
            members.save(SpaceMember.builder().space(target).user(owner).role(SpaceRole.OWNER).build());
            var bookmark = bookmarks.saveAndFlush(Bookmark.builder().space(source).savedBy(owner).title("source").url("https://example.com/share-race").build());
            return new Long[]{owner.getId(), source.getId(), target.getId(), bookmark.getId()};
        });
        var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> action = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start timed out");
                return bookmarkService.share(ids[0], List.of(ids[3]), ids[2]).shared().size();
            };
            var a = executor.submit(action); var b = executor.submit(action);
            try { assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); } finally { start.countDown(); }
            assertThat(a.get(20, TimeUnit.SECONDS) + b.get(20, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(bookmarks.countBySpaceId(ids[2])).isEqualTo(1);
            verify(ai, timeout(3000).times(1)).requestAnalysis(any());
        } finally {
            tx.executeWithoutResult(status -> { spaces.deleteById(ids[1]); spaces.deleteById(ids[2]); spaces.flush(); users.deleteById(ids[0]); });
        }
    }

    @Test void simultaneousReanalysisCreatesOnlyOneRequest() throws Exception {
        var tx = new TransactionTemplate(transactions);
        Long[] ids = tx.execute(status -> {
            var owner = users.save(User.builder().email(UUID.randomUUID() + "@analysis-race.test").name("owner").password("encoded").build());
            var space = spaces.save(Space.builder().name("race").type(SpaceType.PERSONAL).owner(owner).build());
            members.save(SpaceMember.builder().space(space).user(owner).role(SpaceRole.OWNER).build());
            var bookmark = Bookmark.builder().space(space).savedBy(owner).title("race").url("https://example.com/race").build();
            bookmark.completeAnalysis("old", "dev", List.of());
            bookmarks.saveAndFlush(bookmark);
            return new Long[]{owner.getId(), space.getId(), bookmark.getId()};
        });
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> action = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start timed out");
                service.summarize(ids[0], ids[2]);
                return true;
            };
            var a = executor.submit(action); var b = executor.submit(action);
            try { assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); } finally { start.countDown(); }
            assertThat(a.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(b.get(20, TimeUnit.SECONDS)).isTrue();
            verify(ai, timeout(3000).times(1)).requestAnalysis(any());
            verify(ai, after(300).times(1)).requestAnalysis(any());
        } finally {
            tx.executeWithoutResult(status -> { spaces.deleteById(ids[1]); spaces.flush(); users.deleteById(ids[0]); });
        }
    }
}
