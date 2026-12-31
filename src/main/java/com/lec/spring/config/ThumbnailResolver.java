package com.lec.spring.config;

import com.lec.spring.service.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;

// - 작은 이미지가 없으면(이미 작은 사진, WEBP, 이전에 올린 사진) 원본으로 응답
class ThumbnailResolver extends PathResourceResolver {
    private static final String PREFIX = FileStorageService.THUMBNAIL_DIRECTORY + "/";

    @Override
    protected Resource getResource(String resourcePath, Resource location) throws IOException {
        Resource found = super.getResource(resourcePath, location);
        return found != null || !resourcePath.startsWith(PREFIX) ? found
                : super.getResource(resourcePath.substring(PREFIX.length()), location);
    }
}
