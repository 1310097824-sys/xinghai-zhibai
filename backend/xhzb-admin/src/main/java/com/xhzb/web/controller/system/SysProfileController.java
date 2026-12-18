package com.xhzb.web.controller.system;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.xhzb.common.annotation.Log;
import com.xhzb.common.config.RuoYiConfig;
import com.xhzb.common.core.controller.BaseController;
import com.xhzb.common.core.domain.AjaxResult;
import com.xhzb.common.core.domain.entity.SysUser;
import com.xhzb.common.core.domain.model.LoginUser;
import com.xhzb.common.enums.BusinessType;
import com.xhzb.common.utils.DateUtils;
import com.xhzb.common.utils.SecurityUtils;
import com.xhzb.common.utils.StringUtils;
import com.xhzb.common.utils.file.FileUploadUtils;
import com.xhzb.common.utils.file.FileUtils;
import com.xhzb.common.utils.file.MimeTypeUtils;
import com.xhzb.oss.client.OSSAliyunFileStorageService;
import com.xhzb.framework.web.service.TokenService;
import com.xhzb.system.service.ISysUserService;

/**
 * 个人信息 业务处理
 * 
 * @author ruoyi
 */
@RestController
@RequestMapping("/system/user/profile")
public class SysProfileController extends BaseController
{
    @Autowired
    private ISysUserService userService;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private OSSAliyunFileStorageService fileStorageService;

    /**
     * 个人信息
     */
    @GetMapping
    public AjaxResult profile()
    {
        LoginUser loginUser = getLoginUser();
        SysUser user = loginUser.getUser();
        AjaxResult ajax = AjaxResult.success(user);
        ajax.put("roleGroup", userService.selectUserRoleGroup(loginUser.getUsername()));
        ajax.put("postGroup", userService.selectUserPostGroup(loginUser.getUsername()));
        return ajax;
    }

    /**
     * 修改用户
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult updateProfile(@RequestBody SysUser user)
    {
        LoginUser loginUser = getLoginUser();
        SysUser currentUser = loginUser.getUser();
        currentUser.setNickName(user.getNickName());
        currentUser.setEmail(user.getEmail());
        currentUser.setPhonenumber(user.getPhonenumber());
        currentUser.setSex(user.getSex());
        if (StringUtils.isNotEmpty(user.getPhonenumber()) && !userService.checkPhoneUnique(currentUser))
        {
            return error("修改用户'" + loginUser.getUsername() + "'失败，手机号码已存在");
        }
        if (StringUtils.isNotEmpty(user.getEmail()) && !userService.checkEmailUnique(currentUser))
        {
            return error("修改用户'" + loginUser.getUsername() + "'失败，邮箱账号已存在");
        }
        if (userService.updateUserProfile(currentUser) > 0)
        {
            // 更新缓存用户信息
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("修改个人信息异常，请联系管理员");
    }

    /**
     * 重置密码
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE)
    @PutMapping("/updatePwd")
    public AjaxResult updatePwd(@RequestBody Map<String, String> params)
    {
        String oldPassword = params.get("oldPassword");
        String newPassword = params.get("newPassword");
        LoginUser loginUser = getLoginUser();
        Long userId = loginUser.getUserId();
        String password = loginUser.getPassword();
        if (!SecurityUtils.matchesPassword(oldPassword, password))
        {
            return error("修改密码失败，旧密码错误");
        }
        if (SecurityUtils.matchesPassword(newPassword, password))
        {
            return error("新密码不能与旧密码相同");
        }
        newPassword = SecurityUtils.encryptPassword(newPassword);
        if (userService.resetUserPwd(userId, newPassword) > 0)
        {
            // 更新缓存用户密码&密码最后更新时间
            loginUser.getUser().setPwdUpdateDate(DateUtils.getNowDate());
            loginUser.getUser().setPassword(newPassword);
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("修改密码异常，请联系管理员");
    }

    /**
     * 头像上传
     */
    @Log(title = "用户头像", businessType = BusinessType.UPDATE)
    @PostMapping("/avatar")
    public AjaxResult avatar(@RequestParam("avatarfile") MultipartFile file) throws Exception
    {
        if (!file.isEmpty())
        {
            LoginUser loginUser = getLoginUser();
            // 校验图片类型
            String extension = "";
            String originalFilename = file.getOriginalFilename();
            if (StringUtils.isNotEmpty(originalFilename) && originalFilename.contains("."))
            {
                extension = originalFilename.substring(originalFilename.lastIndexOf("."));
            }
            if (!StringUtils.containsAnyIgnoreCase(extension, MimeTypeUtils.IMAGE_EXTENSION))
            {
                return error("上传图片异常，仅支持图片类型");
            }
            // 上传到 OSS：xhzb/avatar/年/月/日/uuid.后缀
            String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
            String objectName = "xhzb/avatar/" + datePath + "/" + UUID.randomUUID().toString() + extension;
            String avatar = fileStorageService.store(objectName, file.getInputStream());
            if (userService.updateUserAvatar(loginUser.getUserId(), avatar))
            {
                // 不再删除旧头像文件：保留下来供"切回上一张"使用。
                // 旧 OSS 文件会占用少量空间，如需清理可后续加定时任务按保留策略删除。
                AjaxResult ajax = AjaxResult.success();
                ajax.put("imgUrl", avatar);
                // 更新缓存用户头像
                loginUser.getUser().setAvatar(avatar);
                tokenService.setLoginUser(loginUser);
                return ajax;
            }
        }
        return error("上传图片异常，请联系管理员");
    }

    /**
     * 恢复头像到指定的历史地址（不重新上传文件，仅更新数据库中的头像地址）
     */
    @Log(title = "用户头像", businessType = BusinessType.UPDATE)
    @PutMapping("/avatar/restore")
    public AjaxResult restoreAvatar(@RequestParam("avatar") String avatar)
    {
        if (StringUtils.isEmpty(avatar))
        {
            return error("头像地址为空");
        }
        LoginUser loginUser = getLoginUser();
        if (userService.updateUserAvatar(loginUser.getUserId(), avatar))
        {
            loginUser.getUser().setAvatar(avatar);
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("恢复头像异常，请联系管理员");
    }
}
