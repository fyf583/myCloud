package com.fyf.service.impl;

import com.fyf.constant.RedisKeys;
import com.fyf.dto.UserDTO;
import com.fyf.entity.User;
import com.fyf.enums.UserStatusEnum;
import com.fyf.exception.UserException;
import com.fyf.mapper.LoginMapper;
import com.fyf.service.UserService;
import com.fyf.util.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/**
 * 用户资料实现
 * <p>
 * 头像存 Redis（方案：data URL），不落盘也不改表：
 * key = user:avatar:{userId}，value = "data:image/jpeg;base64,..."，不设 TTL。
 * 好处是图片随 /user/me 一起返回，前端 &lt;img src&gt; 直接可用，
 * 不需要静态资源映射，也不需要网关白名单。
 * <p>
 * 注意：Redis 重启且未落盘时头像会丢，重新上传即可；
 * 若将来要持久化，只需改本类的 getAvatar/saveAvatar/deleteAvatar 三个方法，前端与接口形状不变。
 */
@Service
@Slf4j
public class UserServiceImpl implements UserService {

    /** 站长用户 id：与网关保持一致（环境变量 MYCLOUD_OWNER_USER_ID），只用于 /user/me 的 owner 标记 */
    @Value("${mycloud.owner-user-id:1}")
    private Long ownerUserId;

    /** 头像在 Redis 中的 key 前缀（统一维护在 common 的 RedisKeys） */
    public static final String AVATAR_KEY_PREFIX = RedisKeys.USER_AVATAR_PREFIX;

    /** 允许的图片类型（前端会先压缩成 jpeg，这里兼容常见图片类型） */
    private static final Set<String> ALLOWED_TYPES =
            Set.of("image/jpeg", "image/png", "image/gif", "image/webp");

    /** 单张头像上限 2MB，与 application.yml 中 multipart 限制保持一致 */
    private static final long MAX_AVATAR_SIZE = 2L * 1024 * 1024;

    /** 个人介绍最大长度（与 user.bio 字段一致） */
    private static final int MAX_BIO_LENGTH = 200;

    @Autowired
    private LoginMapper loginMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public UserDTO getMe() {
        Long userId = currentUserId();
        User user = loginMapper.selectUserById(userId);
        if (user == null) {
            throw new UserException("用户不存在或已被禁用");
        }
        UserDTO dto = new UserDTO();
        dto.setId(user.getId());
        dto.setUsername(user.getUsername());
        dto.setEmail(user.getEmail());
        dto.setBio(user.getBio());
        dto.setAvatar(getAvatar(userId));
        dto.setOwner(ownerUserId != null && ownerUserId.equals(user.getId()));
        return dto;
    }

    @Override
    public void banUser(Long userId) {
        if (userId == null) {
            throw new UserException("用户 id 不能为空");
        }
        if (ownerUserId != null && ownerUserId.equals(userId)) {
            throw new UserException("不能封禁站长账号");
        }
        if (loginMapper.updateUserStatus(userId, UserStatusEnum.LOCKED.getCode()) != 1) {
            throw new UserException("用户不存在");
        }
        // 关键：删掉 Redis 会话，已登录的 token 立刻失效（登录 SQL 带 status=1，之后也登不进来）
        stringRedisTemplate.delete(RedisKeys.LOGIN_TOKEN_PREFIX + userId);
    }

    @Override
    public void unbanUser(Long userId) {
        if (userId == null) {
            throw new UserException("用户 id 不能为空");
        }
        if (loginMapper.updateUserStatus(userId, UserStatusEnum.NORMAL.getCode()) != 1) {
            throw new UserException("用户不存在");
        }
    }

    @Override
    public UserDTO getOwnerProfile() {
        User user = loginMapper.selectUserById(ownerUserId);
        if (user == null) {
            throw new UserException("站长账号不存在");
        }
        UserDTO dto = new UserDTO();
        dto.setId(user.getId());
        dto.setUsername(user.getUsername());
        dto.setEmail(user.getEmail());
        dto.setBio(user.getBio());
        dto.setAvatar(getAvatar(user.getId()));
        dto.setOwner(true);
        return dto;
    }

    @Override
    public void updateBio(String bio) {
        Long userId = currentUserId();
        String value = bio == null ? "" : bio.trim();
        if (value.length() > MAX_BIO_LENGTH) {
            throw new UserException("个人介绍不能超过 " + MAX_BIO_LENGTH + " 字");
        }
        if (loginMapper.updateUserBio(userId, value.isEmpty() ? null : value) != 1) {
            throw new UserException("保存失败，请稍后重试");
        }
        log.info("用户 {} 更新个人介绍，长度 {}", userId, value.length());
    }

    @Override
    public String uploadAvatar(MultipartFile file) {
        Long userId = currentUserId();
        if (file == null || file.isEmpty()) {
            throw new UserException("请选择要上传的头像图片");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new UserException("头像不能超过 2MB");
        }
        String contentType = file.getContentType();
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(type)) {
            throw new UserException("仅支持 jpg / png / gif / webp 格式的图片");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UserException("头像读取失败，请重试");
        }
        // 扩展名/Content-Type 都可以伪造，再看一眼文件头，防止把别的文件改名成 .jpg
        if (!matchesImageMagic(bytes)) {
            throw new UserException("文件内容不是有效的图片");
        }

        String dataUrl = "data:" + type + ";base64," + Base64.getEncoder().encodeToString(bytes);
        stringRedisTemplate.opsForValue().set(AVATAR_KEY_PREFIX + userId, dataUrl);
        log.info("用户 {} 更新头像，大小 {} 字节", userId, bytes.length);
        return dataUrl;
    }

    @Override
    public void deleteAvatar() {
        Long userId = currentUserId();
        stringRedisTemplate.delete(AVATAR_KEY_PREFIX + userId);
        log.info("用户 {} 删除头像", userId);
    }

    /* ---------------- 内部方法 ---------------- */

    private String getAvatar(Long userId) {
        return stringRedisTemplate.opsForValue().get(AVATAR_KEY_PREFIX + userId);
    }

    private Long currentUserId() {
        Long userId = UserContext.getCurrentUserId();
        if (userId == null) {
            // 只有绕过网关直接访问 8081 时才会走到这里
            throw new UserException("请先登录");
        }
        return userId;
    }

    /** 校验图片文件头：JPEG / PNG / GIF / WEBP */
    private boolean matchesImageMagic(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return false;
        }
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return true;
        }
        // PNG: 89 50 4E 47
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return true;
        }
        // GIF: GIF8
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8') {
            return true;
        }
        // WEBP: RIFF....WEBP
        return bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
    }
}
