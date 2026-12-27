package com.lotus.bixi.ai.api.feign;

import com.lotus.bixi.ai.api.config.ConditionalOnAiEnabled;
import com.lotus.bixi.ai.api.constant.AiConstants;
import com.lotus.bixi.ai.api.dto.ChatDTO;
import com.lotus.bixi.ai.api.vo.ChatVO;
import com.lotus.bixi.common.core.util.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * AI 远程服务接口
 *
 * @author bixi
 * @date 2025-01-01
 */
@FeignClient(contextId = "remoteAiService", value = AiConstants.AI_SERVICE)
@ConditionalOnAiEnabled
public interface RemoteAiService {

    @PostMapping("/ai/chat")
    R<ChatVO> chat(@RequestBody ChatDTO request);

}
