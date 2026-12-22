package com.researchos.integration.zotero.service;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.integration.zotero.dto.ZoteroAttachmentResponse;
import com.researchos.integration.zotero.dto.ZoteroCollectionResponse;
import com.researchos.integration.zotero.dto.ZoteroItemDetailResponse;
import com.researchos.integration.zotero.dto.ZoteroItemPageResponse;
import com.researchos.integration.zotero.dto.ZoteroItemSummaryResponse;
import com.researchos.integration.zotero.dto.ZoteroLibrariesResponse;
import com.researchos.integration.zotero.dto.ZoteroLibraryResponse;
import com.researchos.integration.zotero.entity.UserIntegration;
import com.researchos.integration.zotero.provider.ZoteroConnectionContext;
import com.researchos.integration.zotero.provider.ZoteroProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Supplier;

/**
 * Zotero 文献库只读浏览：Library、Collection、Item 与条目详情。
 * 所有查询都按当前用户 + 连接归属校验，凭证只在服务端解密使用；
 * 凭证失效时把连接状态标记为 EXPIRED，提示用户重新授权。
 */
@Service
public class ZoteroLibraryService {

    private static final int DEFAULT_PAGE_SIZE = 25;
    private static final int MAX_PAGE_SIZE = 100;

    private final ZoteroConnectionService connectionService;
    private final ZoteroProvider provider;

    public ZoteroLibraryService(ZoteroConnectionService connectionService, ZoteroProvider provider) {
        this.connectionService = connectionService;
        this.provider = provider;
    }

    public ZoteroLibrariesResponse libraries(Long userId, Long integrationId) {
        UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
        ZoteroConnectionContext context = connectionService.contextOf(connection);
        List<ZoteroLibraryResponse> libraries = execute(connection.getId(),
                () -> provider.getLibraries(context)).stream()
                .map(lib -> new ZoteroLibraryResponse(lib.libraryType(), lib.libraryId(), lib.name()))
                .toList();
        return new ZoteroLibrariesResponse(connection.getId(), connection.getExternalUsername(), libraries);
    }

    public List<ZoteroCollectionResponse> collections(Long userId, Long integrationId,
                                                      String libraryType, String libraryId) {
        UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
        String type = connectionService.normalizeLibraryType(libraryType);
        String id = connectionService.normalizeLibraryId(connection, type, libraryId);
        ZoteroConnectionContext context = connectionService.contextOf(connection);
        return execute(connection.getId(), () -> provider.getCollections(context, type, id)).stream()
                .map(item -> new ZoteroCollectionResponse(item.key(), item.name(), item.parentKey(), item.version()))
                .toList();
    }

    public ZoteroItemPageResponse items(Long userId, Long integrationId, String libraryType, String libraryId,
                                        String collectionKey, Integer page, Integer pageSize) {
        UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
        String type = connectionService.normalizeLibraryType(libraryType);
        String id = connectionService.normalizeLibraryId(connection, type, libraryId);
        int safePage = page == null || page < 1 ? 1 : page;
        int safeSize = pageSize == null || pageSize < 1 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
        String normalizedCollection = collectionKey == null || collectionKey.isBlank() ? null : collectionKey.trim();
        if (normalizedCollection != null && !normalizedCollection.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "Collection 标识不合法");
        }
        ZoteroConnectionContext context = connectionService.contextOf(connection);
        ZoteroProvider.ItemPage pageData = execute(connection.getId(),
                () -> provider.getItems(context, type, id, normalizedCollection, safePage, safeSize));
        List<ZoteroItemSummaryResponse> items = pageData.items().stream()
                .map(this::toItemSummary).toList();
        return new ZoteroItemPageResponse(items, safePage, safeSize, pageData.total());
    }

    public ZoteroItemDetailResponse item(Long userId, Long integrationId, String libraryType, String libraryId,
                                         String itemKey) {
        UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
        String type = connectionService.normalizeLibraryType(libraryType);
        String id = connectionService.normalizeLibraryId(connection, type, libraryId);
        if (itemKey == null || !itemKey.trim().matches("[A-Za-z0-9_-]{1,64}")) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "条目标识不合法");
        }
        ZoteroConnectionContext context = connectionService.contextOf(connection);
        ZoteroProvider.ItemDetail detail = execute(connection.getId(),
                () -> provider.getItem(context, type, id, itemKey.trim()));
        List<ZoteroAttachmentResponse> attachments = detail.attachments().stream()
                .map(att -> new ZoteroAttachmentResponse(att.key(), att.title(), att.contentType(), att.linkMode()))
                .toList();
        return new ZoteroItemDetailResponse(toItemSummary(detail.item()), attachments, detail.annotationCount());
    }

    private ZoteroItemSummaryResponse toItemSummary(ZoteroProvider.ItemSummary item) {
        return new ZoteroItemSummaryResponse(item.key(), item.title(), item.itemType(),
                item.creators(), item.year(), item.publicationTitle(), item.doi());
    }

    /** 凭证失效时标记连接为 EXPIRED；其余异常原样抛出 */
    private <T> T execute(Long integrationId, Supplier<T> action) {
        try {
            return action.get();
        } catch (BusinessException ex) {
            if (ex.getResultCode() == ResultCode.ZOTERO_AUTH_FAILED) {
                connectionService.markExpired(integrationId, ex.getMessage());
            }
            throw ex;
        }
    }

}
