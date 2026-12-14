package com.ssok.server.domain.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.ssok.server.common.exception.AiServerException;
import com.ssok.server.domain.ai.client.dto.AiSearchResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiServerClientLegacyPermissionsTest {

    @Test
    void spaceVectorDeletionUsesAgreedPathAndSecret() {
        org.springframework.test.util.ReflectionTestUtils.setField(aiServerClient, "vectorDeleteSecret", "test-only-secret");
        server.expect(requestTo("http://ai-server/api/v1/ai/vectors?space_id=8"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("X-AI-Secret", "test-only-secret"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withStatus(org.springframework.http.HttpStatus.NO_CONTENT));
        aiServerClient.deleteSpaceVectors(8L);
        server.verify();
    }

    @Test
    void vectorDeletionRequiresSecretAndDoesNotAcceptUnexpectedSuccessStatus() {
        assertThatThrownBy(() -> aiServerClient.deleteSpaceVectors(8L)).isInstanceOf(AiServerException.class);
        org.springframework.test.util.ReflectionTestUtils.setField(aiServerClient, "vectorDeleteSecret", "test-only-secret");
        server.expect(requestTo("http://ai-server/api/v1/ai/vectors?space_id=8")).andRespond(withSuccess());
        assertThatThrownBy(() -> aiServerClient.deleteSpaceVectors(8L)).isInstanceOf(AiServerException.class);
        server.verify();
    }

    private MockRestServiceServer server;
    private AiServerClient aiServerClient;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-server");
        server = MockRestServiceServer.bindTo(builder).build();
        aiServerClient = new AiServerClient(builder.build());
    }

    @Test
    void emptySearchScopeDoesNotCallAi() {
        assertThat(aiServerClient.search("query", 5, List.of())).isEmpty();
        server.verify();
    }
}
