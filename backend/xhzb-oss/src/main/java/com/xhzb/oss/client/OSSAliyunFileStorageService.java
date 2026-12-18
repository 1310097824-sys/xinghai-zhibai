package com.xhzb.oss.client;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.CannedAccessControlList;
import com.aliyun.oss.model.DeleteObjectsRequest;
import com.aliyun.oss.model.PutObjectRequest;
import com.aliyun.oss.model.PutObjectResult;
import com.xhzb.oss.properties.AliOssConfigProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class OSSAliyunFileStorageService {

    @Autowired
    OSS ossClient;

    @Autowired
    AliOssConfigProperties aliOssConfigProperties;

    /**
     * 上传文件
     * @param objectName  文件名
     * @param inputStream  文件流对象
     * @return
     */
    public String store(String objectName, InputStream inputStream) {
        //文件读取路径
        String url = null;
        // 判断文件
        if (inputStream == null) {
            log.error("上传文件：objectName{}文件流为空", objectName);
            return url;
        }
        log.info("OSS文件上传开始：{}", objectName);
        try {
            String bucketName = aliOssConfigProperties.getBucketName();
            // 上传文件
            PutObjectRequest request = new PutObjectRequest(bucketName, objectName, inputStream);

            PutObjectResult result = ossClient.putObject(request);
            // 设置单个文件公开读（阿里云已禁止 setBucketAcl 设置整个 bucket 公共读）
            try {
                ossClient.setObjectAcl(bucketName, objectName, CannedAccessControlList.PublicRead);
            } catch (Exception aclEx) {
                log.warn("设置文件公开读权限失败（文件已上传成功）：{}", aclEx.getMessage());
            }
            if (result != null) {
                log.info("OSS文件上传成功：{}", objectName);

            }
        } catch (OSSException oe) {
            log.error("OSS文件上传错误:{}", oe);
        } catch (ClientException ce) {
            log.error("OSS文件上传客户端错误:{}", ce);
        }
        //文件访问路径规则 https://BucketName.Endpoint/ObjectName
        // endpoint 可能配置了 https:// 前缀，需去掉避免拼出 https://bucket.https://endpoint 的错误地址
        StringBuilder stringBuilder = new StringBuilder("https://");
        stringBuilder
                .append(aliOssConfigProperties.getBucketName())
                .append(".")
                .append(normalizeEndpoint(aliOssConfigProperties.getEndpoint()))
                .append("/")
                .append(objectName);
        return stringBuilder.toString();
    }

    /**
     * 去掉 endpoint 的协议前缀和末尾斜杠，避免拼接出错误的文件访问地址
     */
    private String normalizeEndpoint(String endpoint) {
        if (endpoint == null) {
            return "";
        }
        return endpoint.replaceFirst("^https?://", "").replaceAll("/+$", "");
    }

    /**
     * 根据url从oss中下载文件
     *
     * @param pathUrl 文件的完整访问地址
     * @return 文件输入流（由调用方负责关闭）
     */
    public InputStream download(String pathUrl) {
        String prefix = "https://" + aliOssConfigProperties.getBucketName() + "." + normalizeEndpoint(aliOssConfigProperties.getEndpoint()) + "/";
        String key = pathUrl.replace(prefix, "");
        return ossClient.getObject(aliOssConfigProperties.getBucketName(), key).getObjectContent();
    }

    /**
     * 根据url删除文件
     * @param pathUrl   url地址（全路径）
     */
    public void delete(String pathUrl) {
        String prefix = "https://"+aliOssConfigProperties.getBucketName()+"."+ normalizeEndpoint(aliOssConfigProperties.getEndpoint())+"/";
        String key = pathUrl.replace(prefix, "");
        List<String> keys = new ArrayList<>();
        keys.add(key);
        // 删除Objects
        ossClient.deleteObjects(new DeleteObjectsRequest(aliOssConfigProperties.getBucketName()).withKeys(keys));

    }

}
