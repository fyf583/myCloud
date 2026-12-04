package com.fyf.controller;

import com.fyf.dto.ProfileDTO;
import com.fyf.dto.UserDTO;
import com.fyf.result.Result;
import com.fyf.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 当前登录用户资料（网关已鉴权，userId 由 X-User-Id 透传）
 * <pre>
 * GET    /user/me           获取资料 { id, username, email, bio, avatar }
 * POST   /user/me/profile   修改个人信息（当前只有 bio）
 * POST   /user/me/avatar    上传头像（multipart，字段名 file），返回 data URL
 * DELETE /user/me/avatar    删除头像
 * </pre>
 * 注意：上传路径刻意不叫 /user/avatar，避免与"免鉴权的静态资源前缀"混淆。
 */
@RestController
@Slf4j
@RequestMapping("/user")
public class UserController {

    @Resource
    private UserService userService;

    /** 当前用户资料 */
    @GetMapping("/me")
    public Result<UserDTO> me() {
        return Result.success(userService.getMe());
    }

    /**
     * 站长的公开资料（游客可见）：首页资料卡固定显示站长，不随登录账号变化。
     * 注意路径必须精确匹配 /user/owner，网关对它单独放行。
     */
    @GetMapping("/owner")
    public Result<UserDTO> ownerProfile() {
        return Result.success(userService.getOwnerProfile());
    }

    /** 上传头像 */
    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<String> uploadAvatar(@RequestParam("file") MultipartFile file) {
        return Result.success(userService.uploadAvatar(file));
    }

    /** 删除头像 */
    @DeleteMapping("/me/avatar")
    public Result<Void> deleteAvatar() {
        userService.deleteAvatar();
        return Result.success();
    }

    /** 修改个人信息（目前只有个人介绍） */
    @PostMapping("/me/profile")
    public Result<Void> updateProfile(@RequestBody ProfileDTO profileDTO) {
        userService.updateBio(profileDTO == null ? null : profileDTO.getBio());
        return Result.success();
    }

    /** 封号（仅站长）：status=2 + 删 Redis 会话，立即踢下线且无法再登录 */
    @PostMapping("/ban/{userId}")
    public Result<Void> banUser(@PathVariable("userId") Long userId) {
        userService.banUser(userId);
        return Result.success();
    }

    /** 解封（仅站长） */
    @PostMapping("/unban/{userId}")
    public Result<Void> unbanUser(@PathVariable("userId") Long userId) {
        userService.unbanUser(userId);
        return Result.success();
    }
}
