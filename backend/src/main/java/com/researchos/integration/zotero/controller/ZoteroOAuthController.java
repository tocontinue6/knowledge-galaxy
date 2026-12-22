package com.researchos.integration.zotero.controller;

import com.researchos.integration.zotero.service.ZoteroLoginService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Zotero OAuth 统一回调端点：登录、绑定、文献库连接共用。
 * 匿名访问；内部校验一次性 state 后 302 跳回前端对应页面（错误也以跳转携带可读信息）。
 */
@Tag(name = "Zotero 授权")
@RestController
@RequestMapping("/api/v1/zotero/oauth")
public class ZoteroOAuthController {

    private final ZoteroLoginService zoteroLoginService;

    public ZoteroOAuthController(ZoteroLoginService zoteroLoginService) {
        this.zoteroLoginService = zoteroLoginService;
    }

    @Operation(summary = "Zotero OAuth 回调（登录/绑定/连接共用）")
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String state,
                                         @RequestParam(name = "oauth_token", required = false) String oauthToken,
                                         @RequestParam(name = "oauth_verifier", required = false) String oauthVerifier) {
        String redirectUrl = zoteroLoginService.handleCallback(state, oauthToken, oauthVerifier);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(redirectUrl)).build();
    }
}
