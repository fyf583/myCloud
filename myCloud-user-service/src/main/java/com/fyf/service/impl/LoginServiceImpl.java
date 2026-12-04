package com.fyf.service.impl;

import com.fyf.constant.RedisKeys;
import com.fyf.dto.LoginDTO;
import com.fyf.dto.RegisterDTO;
import com.fyf.entity.User;
import com.fyf.mapper.LoginMapper;
import com.fyf.service.LoginService;
import com.fyf.enums.UserStatusEnum;
import com.fyf.exception.LoginException;
import com.fyf.util.CaptchaUtil;
import com.fyf.vo.CaptchaVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.fyf.util.JwtUtil;
import com.fyf.util.UserContext;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class LoginServiceImpl implements LoginService {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private LoginMapper loginMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private DefaultRedisScript<Long> checkCaptchaScript;

    public static final String LOGIN_KEY_PREFIX = RedisKeys.LOGIN_TOKEN_PREFIX;
    public static final String LOGIN_KEY_CAPTCHA = RedisKeys.LOGIN_CAPTCHA_PREFIX;

    /** 连续登录失败上限：达到后锁定 LOGIN_FAIL_WINDOW_MINUTES 分钟 */
    private static final int MAX_LOGIN_FAIL = 5;

    /** 登录失败计数窗口（分钟） */
    private static final long LOGIN_FAIL_WINDOW_MINUTES = 10;

    /** 邮箱格式：与 RegisterDTO 上的 @Pattern 一致，服务层再兜底校验一次 */
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final int EMAIL_MAX_LENGTH = 100;

    /**
     * 登录方法
     * 每次登录都会生成新 token，覆盖 Redis 中该用户的旧 token（实现单点登录，旧设备被踢下线）
     * @param loginDTO 账号密码登录
     * @return 返回token
     */
    public String login(LoginDTO loginDTO, String clientIp) {
        String username = loginDTO.getUsername() == null ? "" : loginDTO.getUsername().trim();
        String password = loginDTO.getPassword();
        // 失败计数按「IP + 用户名」分开记：别人在别的 IP 上试错不会把站长的号锁住，
        // 你自己换网络（教室 / 热点）就是一份新的计数，完全不受影响。
        String ipPart = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String failKey = RedisKeys.LOGIN_FAIL_PREFIX + ipPart + ":" + username;

        // 失败次数达上限直接拒绝：不再查库/比对密码，避免暴力破解拖慢数据库
        if (isLoginLocked(failKey)) {
            throw new LoginException("密码错误次数过多，请 " + LOGIN_FAIL_WINDOW_MINUTES + " 分钟后再试");
        }

        User user = loginMapper.selectUserByUsername(username);
        if (user == null || password == null || !passwordEncoder.matches(password, user.getPassword())) {
            recordLoginFail(failKey);
            // 用户不存在和密码错误返回同一句话，避免暴露账号是否存在
            throw new LoginException("用户名或密码错误");
        }

        // 登录成功清空失败计数
        stringRedisTemplate.delete(failKey);

        // 生成token，存入Redis
        Long userId = user.getId();
        String token = JwtUtil.createToken(userId);
        stringRedisTemplate.opsForValue().set(LOGIN_KEY_PREFIX+userId,token,7, TimeUnit.DAYS);

        return token;
    }

    /** 失败次数是否已达上限 */
    private boolean isLoginLocked(String failKey) {
        String value = stringRedisTemplate.opsForValue().get(failKey);
        if (value == null) {
            return false;
        }
        try {
            return Long.parseLong(value) >= MAX_LOGIN_FAIL;
        } catch (NumberFormatException e) {
            stringRedisTemplate.delete(failKey);
            return false;
        }
    }

    /** 记录一次失败：首次失败时设置 10 分钟窗口（固定窗口，从第一次失败算起） */
    private void recordLoginFail(String failKey) {
        Long count = stringRedisTemplate.opsForValue().increment(failKey);
        if (count != null && count == 1L) {
            stringRedisTemplate.expire(failKey, LOGIN_FAIL_WINDOW_MINUTES, TimeUnit.MINUTES);
        }
    }

    /**
     * 注册方法
     * 注册完前端跳转login界面
     * @param registerDTO 账号密码电话验证码
     */
    public void register(RegisterDTO  registerDTO) {
        String userName = registerDTO.getUsername();
        String password = registerDTO.getPassword();
        String password2 = registerDTO.getPassword2();
        if(!password.equals(password2)){
            throw new LoginException("两次密码不同");
        }
        String email = registerDTO.getEmail();
        if(email == null || email.isBlank()){
            throw new LoginException("邮箱不能为空");
        }
        email = email.trim();
        if(email.length() > EMAIL_MAX_LENGTH || !EMAIL_PATTERN.matcher(email).matches()){
            throw new LoginException("邮箱格式不正确");
        }
        String captcha = registerDTO.getCaptcha();
        String captchaKey = registerDTO.getCaptchaKey();
        Long result = stringRedisTemplate.execute(checkCaptchaScript,
                List.of(LOGIN_KEY_CAPTCHA + captchaKey),
                captcha);
        if (result != 1L) {
            throw new LoginException("验证码错误");
        }
        User user = User.builder()
                .username(userName)
                .password(passwordEncoder.encode(password))
                .email(email)
                .status(UserStatusEnum.NORMAL.getCode())
                .build();
        loginMapper.insertUser(user);
    }

    /**
     * 退出登录方法
     * 退出登录后删除token(Redis的也需要删除)
     */
    public void logout() {
        Long userId = UserContext.getCurrentUserId();
        if(userId==null){
            throw new LoginException("请先登录");
        }
        stringRedisTemplate.delete(LOGIN_KEY_PREFIX+userId);
        UserContext.remove();
    }

    /**
     * 获取验证码
     * 验证后记得删除
     * @return 返回验证码和key
     */
    public CaptchaVO captcha(){
        String captcha= CaptchaUtil.createCaptcha();
        String captchaKey= CaptchaUtil.createCaptchaKey();

        stringRedisTemplate.opsForValue().set(LOGIN_KEY_CAPTCHA+captchaKey,captcha,5, TimeUnit.MINUTES);
        CaptchaVO captchaVO=new CaptchaVO();
        captchaVO.setCaptcha(captcha);
        captchaVO.setCaptchaKey(captchaKey);
        return captchaVO;
    }
}
