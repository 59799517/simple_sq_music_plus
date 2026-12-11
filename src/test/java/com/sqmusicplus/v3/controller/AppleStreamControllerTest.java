package com.sqmusicplus.v3.controller;

import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * @Classname AppleStreamControllerTest
 * @Description Apple 下载/解密联调接口冒烟测试（不启动 Spring、不连 wrapper）
 * <p>只验证三件事：路由注册对、参数缺失有 400、wrapper 不可用时不抛栈而是给可读的 JSON 错误。
 * 真实下载/解密要 NAS 上的 wrapper 才能跑，见 /api/plug/apple/stream/plan。</p>
 * <p>运行方式：直接执行 main 方法（本项目接口类测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/3
 * @Created by SQ
 */
@Slf4j
public class AppleStreamControllerTest {

    private static final String SONG_ID = "536115195";

    private static int passCount = 0;

    private static int failCount = 0;

    public static void main(String[] args) throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AppleStreamController()).build();

        // 1. 计划接口：本机没有 wrapper，应该给 200 + code=500 的可读错误，而不是 404/异常
        MvcResult plan = mockMvc.perform(get("/api/plug/apple/stream/plan").param("adamId", SONG_ID)).andReturn();
        JSONObject planJson = body(plan);
        log.info("plan：status={}，code={}，msg={}", plan.getResponse().getStatus(),
                planJson.get("code"), planJson.get("msg"));
        check("plan 路由存在（不是 404）", plan.getResponse().getStatus() != 404);
        check("plan 返回统一结构", planJson.containsKey("code") && planJson.containsKey("msg"));
        check("plan 把失败原因写清楚", String.valueOf(planJson.get("msg")).contains("wrapper-lite"));

        // 2. 缺少 adamId 应该 400
        MvcResult missing = mockMvc.perform(get("/api/plug/apple/stream/plan")).andReturn();
        log.info("plan 缺参数：status={}", missing.getResponse().getStatus());
        check("缺 adamId 返回 400", missing.getResponse().getStatus() == 400);

        // 3. 加密流接口：失败时给 500 + JSON，方便 curl 直接看到原因
        MvcResult encrypted = mockMvc.perform(get("/api/plug/apple/stream/encrypted").param("adamId", SONG_ID)).andReturn();
        log.info("encrypted：status={}，body={}", encrypted.getResponse().getStatus(),
                abbreviate(encrypted.getResponse().getContentAsString()));
        check("encrypted 失败时是 500", encrypted.getResponse().getStatus() == 500);
        check("encrypted 失败时返回 JSON", encrypted.getResponse().getContentAsString().contains("wrapper-lite"));

        // 4. 明文流接口：同上
        MvcResult decrypted = mockMvc.perform(get("/api/plug/apple/stream/decrypted").param("adamId", SONG_ID)).andReturn();
        log.info("decrypted：status={}，body={}", decrypted.getResponse().getStatus(),
                abbreviate(decrypted.getResponse().getContentAsString()));
        check("decrypted 失败时是 500", decrypted.getResponse().getStatus() == 500);

        // 5. 密钥接口：不传 uri 时先解析清单，wrapper 不在也要给可读错误
        MvcResult key = mockMvc.perform(get("/api/plug/apple/stream/key").param("adamId", SONG_ID)).andReturn();
        JSONObject keyJson = body(key);
        log.info("key：code={}，msg={}", keyJson.get("code"), keyJson.get("msg"));
        check("key 路由存在并给出原因", keyJson.containsKey("code") && keyJson.get("msg") != null);

        // 6. 密钥内嵌在清单里（data:;base64,xxx）：不依赖 wrapper，本地解出 32 位 hex
        MvcResult inline = mockMvc.perform(get("/api/plug/apple/stream/key")
                .param("adamId", SONG_ID)
                .param("uri", "data:;base64,AAAAAB/0d/sAHSQLk3Jleg==")).andReturn();
        JSONObject inlineJson = body(inline);
        JSONObject inlineData = inlineJson.getJSONObject("data");
        log.info("key(内嵌)：code={}，data={}", inlineJson.get("code"), inlineData);
        check("内嵌密钥不需要 wrapper 就返回成功", inlineJson.getIntValue("code") == 200 && inlineData != null);
        check("内嵌密钥解出 32 位 hex",
                inlineData != null && "000000001ff477fb001d240b9372657a".equals(inlineData.getString("decryptionKey")));
        check("返回来源标记",
                inlineData != null && String.valueOf(inlineData.getString("keySource")).contains("data URI"));
        check("附带可执行的 ffmpeg 命令", inlineData != null
                && String.valueOf(inlineData.getString("decryptCommand")).contains("-decryption_key 000000001ff477fb001d240b9372657a"));

        // 7. prefetch 密钥：不能用真实 adamId 直接问 wrapper（会被 400 拒绝），失败信息也要能看懂
        MvcResult prefetch = mockMvc.perform(get("/api/plug/apple/stream/key")
                .param("adamId", SONG_ID)
                .param("uri", "skd://itunes.apple.com/P000000000/s1/e1")).andReturn();
        JSONObject prefetchJson = body(prefetch);
        log.info("key(prefetch)：code={}，msg={}", prefetchJson.get("code"), prefetchJson.get("msg"));
        check("prefetch 密钥失败时给出 wrapper 层面的原因",
                prefetchJson.get("msg") != null && String.valueOf(prefetchJson.get("msg")).contains("wrapper /key"));

        log.info("\n======================================================");
        log.info("  AppleStreamControllerTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
    }

    private static JSONObject body(MvcResult result) throws Exception {
        MockHttpServletResponse response = result.getResponse();
        response.setCharacterEncoding("UTF-8");
        String text = response.getContentAsString();
        try {
            return JSONObject.parseObject(text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passCount++;
            log.info("  ✅ {}", name);
        } else {
            failCount++;
            log.info("  ❌ {}", name);
        }
    }
}
