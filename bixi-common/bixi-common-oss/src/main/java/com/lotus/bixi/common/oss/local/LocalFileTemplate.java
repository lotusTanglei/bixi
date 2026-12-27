package com.lotus.bixi.common.oss.local;

import cn.hutool.core.io.FileUtil;
import com.amazonaws.services.s3.model.Bucket;
import com.amazonaws.services.s3.model.S3Object;
import com.amazonaws.services.s3.model.S3ObjectSummary;
import com.lotus.bixi.common.oss.core.FileProperties;
import com.lotus.bixi.common.oss.core.FileTemplate;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;

import java.io.File;
import java.io.InputStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 本地文件读取模式
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@RequiredArgsConstructor
public class LocalFileTemplate implements FileTemplate {

    private final FileProperties properties;

    /**
     * 创建bucket
     *
     * @param bucketName bucket名称
     */
    @Override
    public void createBucket(String bucketName) {
        FileUtil.mkdir(resolveBucketPath(bucketName).toFile());
    }

    /**
     * 获取全部bucket
     * <p>
     * <p>
     * API Documentation</a>
     */
    @Override
    public List<Bucket> getAllBuckets() {
        return Arrays.stream(FileUtil.ls(basePath().toString()))
                .filter(FileUtil::isDirectory)
                .map(dir -> new Bucket(dir.getName()))
                .collect(Collectors.toList());
    }

    /**
     * @param bucketName bucket名称
     * @see <a href= Documentation</a>
     */
    @Override
    public void removeBucket(String bucketName) {
        FileUtil.del(resolveBucketPath(bucketName).toFile());
    }

    /**
     * 上传文件
     *
     * @param bucketName  bucket名称
     * @param objectName  文件名称
     * @param stream      文件流
     * @param contextType 文件类型
     */
    @Override
    public void putObject(String bucketName, String objectName, InputStream stream, String contextType) {
        Path bucket = resolveBucketPath(bucketName);
        Path target = resolveObjectPath(bucketName, objectName);
        // 当 Bucket 不存在时创建
        if (!FileUtil.isDirectory(bucket.toFile())) {
            createBucket(bucketName);
        }
        FileUtil.mkdir(target.getParent().toFile());
        // 写入文件
        FileUtil.writeFromStream(stream, target.toFile());
    }

    /**
     * 获取文件
     *
     * @param bucketName bucket名称
     * @param objectName 文件名称
     * @return 二进制流
     */
    @Override
    @SneakyThrows
    public S3Object getObject(String bucketName, String objectName) {
        S3Object s3Object = new S3Object();
        s3Object.setObjectContent(FileUtil.getInputStream(resolveObjectPath(bucketName, objectName).toFile()));
        return s3Object;
    }

    /**
     * @param bucketName
     * @param objectName
     * @throws Exception
     */
    @Override
    public void removeObject(String bucketName, String objectName) throws Exception {
        FileUtil.del(resolveObjectPath(bucketName, objectName).toFile());
    }

    /**
     * 上传文件
     *
     * @param bucketName  bucket名称
     * @param objectName  文件名称
     * @param stream      文件流
     * @throws Exception
     */
    @Override
    public void putObject(String bucketName, String objectName, InputStream stream) throws Exception {
        putObject(bucketName, objectName, stream, null);
    }

    /**
     * 根据文件前置查询文件
     *
     * @param bucketName bucket名称
     * @param prefix     前缀
     * @param recursive  是否递归查询
     * @return S3ObjectSummary 列表
     * @see <a href="http://docs.aws.amazon.com/goto/WebAPI/s3-2006-03-01/ListObjects">AWS
     * API Documentation</a>
     */
    @Override
    public List<S3ObjectSummary> getAllObjectsByPrefix(String bucketName, String prefix, boolean recursive) {
        Path bucket = resolveBucketPath(bucketName);

        return Arrays.stream(FileUtil.ls(bucket.toString())).filter(file -> file.getName().startsWith(prefix)).map(file -> {
            S3ObjectSummary summary = new S3ObjectSummary();
            summary.setKey(file.getName());
            return summary;
        }).collect(Collectors.toList());
    }

    private Path basePath() {
        String configured = properties.getLocal() == null ? null : properties.getLocal().getBasePath();
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException("file.local.base-path 未配置");
        }
        return Paths.get(configured).toAbsolutePath().normalize();
    }

    private Path resolveBucketPath(String bucketName) {
        if (bucketName == null || bucketName.isBlank()) {
            throw new IllegalArgumentException("bucket 名称不能为空");
        }
        Path base = basePath();
        Path bucket = resolveRelative(base, bucketName);
        if (!bucket.startsWith(base) || bucket.equals(base)) {
            throw new IllegalArgumentException("非法的 bucket 路径");
        }
        return bucket;
    }

    private Path resolveObjectPath(String bucketName, String objectName) {
        if (objectName == null || objectName.isBlank()) {
            throw new IllegalArgumentException("文件路径不能为空");
        }
        Path bucket = resolveBucketPath(bucketName);
        Path object = resolveRelative(bucket, objectName);
        if (!object.startsWith(bucket) || object.equals(bucket)) {
            throw new IllegalArgumentException("非法的文件路径");
        }
        return object;
    }

    /**
     * 将调用方传入的相对路径解析到父目录内；绝对路径、越界路径和非法字符一律拒绝。
     */
    private static Path resolveRelative(Path parent, String rawPath) {
        try {
            Path relative = Paths.get(rawPath);
            if (relative.isAbsolute()) {
                throw new IllegalArgumentException("不允许绝对路径");
            }
            return parent.resolve(relative).normalize();
        }
        catch (InvalidPathException ex) {
            throw new IllegalArgumentException("非法的文件路径", ex);
        }
    }

}
