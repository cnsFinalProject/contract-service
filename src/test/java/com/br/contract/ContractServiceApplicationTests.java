package com.br.contract;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.web.ServiceTokenInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "SERVICE_TOKEN=" + ContractServiceApplicationTests.TOKEN)
@AutoConfigureMockMvc
class ContractServiceApplicationTests {

	static final String TOKEN = "test-service-token";

	private final MockMvc mockMvc;

	ContractServiceApplicationTests(@Autowired MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@Test
	void contextLoads() {
	}

	@Test
	void 내부_API는_서비스_토큰이_없으면_401이다() throws Exception {
		mockMvc.perform(get("/internal/contracts/1/parties").param("userId", "1"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void 설정한_서비스_토큰을_실으면_토큰_검사를_지나간다() throws Exception {
		// 계약이 없으니 404가 나와야 토큰 검사를 지나 서비스까지 갔다는 뜻이다
		mockMvc.perform(get("/internal/contracts/999/parties").param("userId", "1")
						.header(ServiceTokenInterceptor.HEADER, TOKEN))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));
	}

}
