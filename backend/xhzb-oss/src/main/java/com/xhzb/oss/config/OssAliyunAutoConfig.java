package com.xhzb.oss.config;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.CannedAccessControlList;
import com.aliyun.oss.model.CreateBucketRequest;
import com.xhzb.oss.properties.AliOssConfigProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class OssAliyunAutoConfig {

    @Autowired
    AliOssConfigProperties aliOssConfigProperties;

    @Bean
    public OSS ossClient(){
        log.info("-----------------开始创建OSSClient--------------------");
        String accessKeyId = aliOssConfigProperties.getAccessKeyId();
        String accessKeySecret = aliOssConfigProperties.getAccessKeySecret();
        OSS ossClient = new OSSClientBuilder().build(aliOssConfigProperties.getEndpoint(),
                accessKeyId, accessKeySecret);
        // 未配置 OSS 密钥时（占位符未被环境变量替换），跳过所有网络初始化，
        // 保证应用可以正常启动；文件上传功能需要在配置真实密钥后才能使用。
        if (!isConfigured(accessKeyId) || !isConfigured(accessKeySecret)) {
            log.warn("OSS 访问密钥未配置（accessKeyId={}），跳过 bucket 初始化与访问日志设置，文件上传功能暂不可用。", accessKeyId);
            return ossClient;
        }
        // OSS 的网络初始化不应阻断应用启动：密钥无效、被禁用、网络不通或权限不足时，
        // 只记录警告并继续，文件上传功能在密钥修复前不可用。
        try {
            //判断容器是否存在,不存在就创建
            if (!ossClient.doesBucketExist(aliOssConfigProperties.getBucketName())) {
                ossClient.createBucket(aliOssConfigProperties.getBucketName());
                CreateBucketRequest createBucketRequest = new CreateBucketRequest(aliOssConfigProperties.getBucketName());
                //设置问公共可读
                createBucketRequest.setCannedACL(CannedAccessControlList.PublicRead);
                ossClient.createBucket(createBucketRequest);
            }

            // 说明：这里刻意不再开启 OSS bucket 访问日志（原代码 setBucketLogging）。
            // 原因：
            // 1) OSS 会把日志以「bucket名+前缀+时间戳」每小时生成一个文件，堆在同一个 bucket 里，
            //    既污染业务目录，又让对象数快速增长（一年上万个小文件），list 和控制台都很难维护；
            // 2) 业务 bucket 若是 public-read，日志对象会变成公网可读，访问者 IP、UA、对象路径全部暴露；
            // 3) 日志与业务数据混在一起，无法分别设置生命周期和权限，不满足审计要求。
            // 生产环境如需访问审计，正确做法是把日志投递到日志服务 SLS，
            // 或写入独立的私有 bucket（单独 ACL + 生命周期 + 独立 RAM 授权），而不是放在业务 bucket 里。
            // 如需临时排查，可在阿里云控制台单独开启，排查完及时关闭。
        } catch (Exception e) {
            log.warn("OSS 初始化失败（bucket 检查/创建或访问日志设置），已跳过，应用继续启动。原因：{}", e.getMessage());
        }

        log.info("-----------------结束创建OSSClient--------------------");
        return ossClient;
    }

    private boolean isConfigured(String value) {
        return value != null && !value.isBlank() && !value.contains("${");
    }

}
