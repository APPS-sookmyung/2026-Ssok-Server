package com.ssok.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssok.server.domain.ai.client.AiServerClient;
import com.ssok.server.domain.bookmark.entity.Bookmark;
import com.ssok.server.domain.bookmark.repository.BookmarkRepository;
import com.ssok.server.domain.notification.repository.NotificationRepository;
import com.ssok.server.domain.space.entity.*;
import com.ssok.server.domain.space.repository.*;
import com.ssok.server.domain.user.entity.User;
import com.ssok.server.domain.user.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TeamIntegrationPolicyTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SpaceRepository spaces;
    @Autowired SpaceMemberRepository members;
    @Autowired BookmarkRepository bookmarks;
    @Autowired NotificationRepository notifications;
    @MockitoBean AiServerClient ai;
    User owner, editor, viewer;
    Long spaceId, bookmarkId;

    @BeforeEach void setup() {
        owner = user("owner"); editor = user("editor"); viewer = user("viewer");
        var space = spaces.save(Space.builder().name("team").type(SpaceType.TEAM).owner(owner).build());
        spaceId = space.getId();
        membership(space, owner, SpaceRole.OWNER);
        membership(space, editor, SpaceRole.EDITOR);
        membership(space, viewer, SpaceRole.VIEWER);
        bookmarkId = bookmarks.saveAndFlush(Bookmark.builder().space(space).savedBy(owner)
                .url("https://example.com/integration").title("Integration").build()).getId();
    }

    @Test void viewerCannotWriteCommentsDeleteMoveSearchOrAskAi() throws Exception {
        mvc.perform(get("/api/bookmarks/{id}", bookmarkId).with(as(viewer))).andExpect(status().isOk());
        mvc.perform(post("/api/bookmarks/{id}/comments", bookmarkId).with(as(viewer))
                .contentType("application/json").content("{\"content\":\"blocked\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/bookmarks/bulk-delete").with(as(viewer)).contentType("application/json")
                .content("{\"bookmarkIds\":[" + bookmarkId + "]}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/bookmarks/share").with(as(viewer)).contentType("application/json")
                .content("{\"bookmarkIds\":[" + bookmarkId + "],\"targetSpaceId\":" + spaceId + "}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/bookmarks/move").with(as(viewer)).contentType("application/json")
                .content("{\"bookmarkIds\":[" + bookmarkId + "],\"targetSpaceId\":" + spaceId + "}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/ai/search").with(as(viewer)).contentType("application/json")
                .content("{\"query\":\"find\",\"spaceId\":" + spaceId + "}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/conversations").with(as(viewer)).contentType("application/json")
                .content("{\"message\":\"find\",\"spaceId\":" + spaceId + "}"))
                .andExpect(status().isForbidden());
        assertThat(bookmarks.existsById(bookmarkId)).isTrue();
        verifyNoInteractions(ai);
    }

    @Test void shareRequiresWritePermissionOnSourceEvenWhenTargetIsOwned() throws Exception {
        var target = spaces.save(Space.builder().name("personal").type(SpaceType.PERSONAL).owner(viewer).build());
        membership(target, viewer, SpaceRole.OWNER);
        mvc.perform(post("/api/bookmarks/share").with(as(viewer)).contentType("application/json")
                .content("{\"bookmarkIds\":[" + bookmarkId + "],\"targetSpaceId\":" + target.getId() + "}"))
                .andExpect(status().isForbidden());
        assertThat(bookmarks.countBySpaceId(target.getId())).isZero();
        verifyNoInteractions(ai);
    }

    @Test void shareRequiresWritePermissionOnTargetEvenWhenSourceIsWritable() throws Exception {
        var target = spaces.save(Space.builder().name("viewer-target").type(SpaceType.TEAM).owner(owner).build());
        membership(target, owner, SpaceRole.OWNER); membership(target, editor, SpaceRole.VIEWER);
        mvc.perform(post("/api/bookmarks/share").with(as(editor)).contentType("application/json")
                .content("{\"bookmarkIds\":[" + bookmarkId + "],\"targetSpaceId\":" + target.getId() + "}"))
                .andExpect(status().isForbidden());
        assertThat(bookmarks.countBySpaceId(target.getId())).isZero();
        verifyNoInteractions(ai);
    }

    @Test void actualCommentCreationNotifiesOtherMembersOnce() throws Exception {
        mvc.perform(post("/api/bookmarks/{id}/comments", bookmarkId).with(as(editor))
                .contentType("application/json").content("{\"content\":\"useful\"}"))
                .andExpect(status().isCreated());
        assertThat(notifications.countByRecipientIdAndReadAtIsNull(owner.getId())).isEqualTo(1);
        assertThat(notifications.countByRecipientIdAndReadAtIsNull(viewer.getId())).isEqualTo(1);
        assertThat(notifications.countByRecipientIdAndReadAtIsNull(editor.getId())).isZero();
        mvc.perform(get("/api/bookmarks").param("spaceId", spaceId.toString()).with(as(viewer)))
                .andExpect(jsonPath("$.data.content[0].commentCount").value(1))
                .andExpect(jsonPath("$.data.content[0].savedBy.userId").value(owner.getId()));
    }

    private User user(String name) { return users.save(User.builder().name(name).email(name + UUID.randomUUID() + "@integration.test").password("encoded").build()); }
    private void membership(Space space, User user, SpaceRole role) { members.save(SpaceMember.builder().space(space).user(user).role(role).build()); }
    private RequestPostProcessor as(User user) { return authentication(new UsernamePasswordAuthenticationToken(user.getId(), null, List.of())); }
}
