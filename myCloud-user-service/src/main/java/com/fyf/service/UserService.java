package com.fyf.service;

import com.fyf.dto.UserDTO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户资料：只操作「当前登录用户」自己，userId 一律取自网关注入的 X-User-Id
 */
public interface UserService {

    /** 当前用户资料（含头像） */
    UserDTO getMe();

    /** 站长的公开资料（游客可见，首页资料卡用） */
    UserDTO getOwnerProfile();

    /** 上传/覆盖头像，返回可直接给 &lt;img src&gt; 使用的 data URL */
    String uploadAvatar(MultipartFile file);

    /** 删除头像 */
    void deleteAvatar();

    /** 修改个人介绍（≤200 字，空值表示清空） */
    void updateBio(String bio);

    /** 封号：status=2 并删除 Redis 会话（仅站长，网关已拦截） */
    void banUser(Long userId);

    /** 解封：status=1 */
    void unbanUser(Long userId);
}
