package org.sanyuankexie.attendance.service;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.model.MinioConfig;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
public class MinioService {

    private static final String DEFAULT_PUBLIC_URL = "https://api.kexie.space/data/";
    private static final int MAXSIZE = 5 * 1024 * 1024;
    private static final byte[] JPEG_MAGIC = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };
    public static final String MIME_JPEG = "image/jpeg";
    public static final String MIME_PNG = "image/png";

    private final MinioClient minioClient;
    private final String defaultBucketName;
    private final String publicBaseUrl;

    public MinioService(MinioConfig minioConfig, SystemInfo systemInfo) {
        this.defaultBucketName = minioConfig.getBucketName();
        String configuredUrl = systemInfo.getMinioPublicUrl();
        String baseUrl = (configuredUrl != null && !configuredUrl.isBlank())
                ? configuredUrl.trim()
                : DEFAULT_PUBLIC_URL;
        this.publicBaseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";

        MinioClient client = null;
        if (minioConfig.getEndPoint() != null && !minioConfig.getEndPoint().isBlank()) {
            try {
                client = MinioClient.builder()
                        .endpoint(minioConfig.getEndPoint())
                        .credentials(minioConfig.getAccessKey(), minioConfig.getSecretKey())
                        .build();
                initializeBucket(client, defaultBucketName);
            } catch (Exception e) {
                log.error("Minio 初始化失败", e);
            }
        } else {
            log.warn("Minio endpoint 未配置，跳过客户端初始化");
        }
        this.minioClient = client;
    }

    private void initializeBucket(MinioClient client, String bucketName) throws Exception {
        if (bucketName == null || bucketName.isBlank()) {
            return;
        }
        boolean exists = client.bucketExists(BucketExistsArgs.builder()
                .bucket(bucketName)
                .build());
        if (!exists) {
            client.makeBucket(MakeBucketArgs.builder()
                    .bucket(bucketName)
                    .build());
        }
    }

    public String upload(String objectName, InputStream stream, String contentType) throws Exception {
        return upload(objectName, stream, -1L, contentType);
    }

    public String upload(String objectName, InputStream stream, long size, String contentType) throws Exception {
        if (minioClient == null) {
            throw new ServiceException(CExceptionEnum.SERVER_INTERNAL_ERROR, "对象存储未初始化");
        }
        if (objectName == null || objectName.isBlank()
                || objectName.contains("..") || objectName.contains("/") || objectName.contains("\\")) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "非法文件名");
        }
        if (!isAllowedType(contentType)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "仅支持JPEG和PNG格式图片，当前类型：" + contentType);
        }
        if (!isValidExtension(objectName)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件扩展名必须为.jpg/.jpeg/.png");
        }
        if (!isExtensionMatchingType(objectName, contentType)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件扩展名与图片类型不匹配");
        }
        if (size < 0 && stream != null) {
            byte[] bytes = stream.readNBytes(MAXSIZE + 1);
            size = bytes.length;
            stream = new ByteArrayInputStream(bytes);
        }
        if (size > MAXSIZE) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件大小不能超过 5MB");
        }
        InputStream validatedStream = validateMagicBytes(stream, contentType);
        if (exists(objectName)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "已存在相同图片");
        }

        PutObjectArgs.Builder argsBuilder = PutObjectArgs.builder()
                .bucket(defaultBucketName)
                .object(objectName)
                .contentType(contentType);
        argsBuilder.stream(validatedStream, size, -1);
        minioClient.putObject(argsBuilder.build());
        return publicBaseUrl + defaultBucketName + "/" + objectName;
    }

    public List<String> uploadImages(MultipartFile[] files) throws Exception {
        if (files == null || files.length == 0) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "上传文件不能为空");
        }
        if (minioClient == null) {
            throw new ServiceException(CExceptionEnum.SERVER_INTERNAL_ERROR, "对象存储未初始化");
        }

        List<PreparedUpload> prepared = new ArrayList<>(files.length);
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "上传文件不能为空");
            }
            if (file.getSize() > MAXSIZE) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件大小不能超过 5MB");
            }

            String originalFilename = file.getOriginalFilename();
            String ext = extractValidExtension(originalFilename);
            String contentType = file.getContentType();
            if (!isAllowedType(contentType)) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "仅支持JPEG和PNG格式图片，当前类型：" + contentType);
            }
            if (!isExtensionMatchingType(ext, contentType)) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件扩展名与图片类型不匹配");
            }

            try (InputStream inspectStream = file.getInputStream()) {
                validateMagicBytes(inspectStream, contentType);
            }

            String objectName = UUID.randomUUID() + ext;
            prepared.add(new PreparedUpload(file, objectName, contentType));
        }

        List<String> urls = new ArrayList<>(prepared.size());
        List<String> uploadedObjects = new ArrayList<>(prepared.size());
        try {
            for (PreparedUpload item : prepared) {
                try (InputStream inputStream = item.file().getInputStream()) {
                    String url = this.upload(item.objectName(), inputStream, item.file().getSize(), item.contentType());
                    uploadedObjects.add(item.objectName());
                    urls.add(url);
                }
            }
            return urls;
        } catch (Exception e) {
            for (String uploadedObject : uploadedObjects) {
                try {
                    delete(uploadedObject);
                } catch (Exception cleanupEx) {
                    log.warn("清理已上传的孤儿对象失败: objectName={}", uploadedObject, cleanupEx);
                }
            }
            throw e;
        }
    }

    private record PreparedUpload(MultipartFile file, String objectName, String contentType) {
    }

    private InputStream validateMagicBytes(InputStream stream, String contentType) throws IOException {
        if (stream == null) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件内容不能为空");
        }
        byte[] expected = MIME_PNG.equalsIgnoreCase(contentType) ? PNG_MAGIC : JPEG_MAGIC;
        PushbackInputStream pushback = new PushbackInputStream(stream, expected.length);
        byte[] header = new byte[expected.length];
        int totalRead = 0;
        while (totalRead < expected.length) {
            int n = pushback.read(header, totalRead, expected.length - totalRead);
            if (n < 0) {
                break;
            }
            totalRead += n;
        }
        if (totalRead < expected.length || !matchesMagic(header, expected)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "图片文件内容与声明格式不符");
        }
        pushback.unread(header, 0, totalRead);
        return pushback;
    }

    private boolean matchesMagic(byte[] actual, byte[] expected) {
        for (int i = 0; i < expected.length; i++) {
            if (actual[i] != expected[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean isExtensionMatchingType(String nameOrExt, String contentType) {
        String lowerName = nameOrExt.toLowerCase(Locale.ROOT);
        if (MIME_PNG.equalsIgnoreCase(contentType)) {
            return lowerName.endsWith(".png");
        }
        if (MIME_JPEG.equalsIgnoreCase(contentType)) {
            return lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg");
        }
        return false;
    }

    private String extractValidExtension(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件名不能为空");
        }
        int dotIndex = originalFilename.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == originalFilename.length() - 1) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件扩展名必须为.jpg/.jpeg/.png");
        }
        String ext = originalFilename.substring(dotIndex).toLowerCase(Locale.ROOT);
        if (!isValidExtension(ext)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "文件扩展名必须为.jpg/.jpeg/.png");
        }
        return ext;
    }

    private boolean isAllowedType(String contentType) {
        return MIME_JPEG.equalsIgnoreCase(contentType) || MIME_PNG.equalsIgnoreCase(contentType);
    }

    private boolean isValidExtension(String objectName) {
        String lowerName = objectName.toLowerCase(Locale.ROOT);
        return lowerName.endsWith(".jpg")
                || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".png");
    }

    public void delete(String objectName) throws Exception {
        if (minioClient == null) {
            throw new ServiceException(CExceptionEnum.SERVER_INTERNAL_ERROR, "对象存储未初始化");
        }
        minioClient.removeObject(RemoveObjectArgs.builder()
                .bucket(defaultBucketName)
                .object(objectName)
                .build());
    }

    public boolean exists(String objectName) {
        if (minioClient == null) {
            return false;
        }
        try {
            minioClient.statObject(StatObjectArgs.builder()
                    .bucket(defaultBucketName)
                    .object(objectName)
                    .build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
