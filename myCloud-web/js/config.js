/**
 * config.js —— 全局配置
 * 说明：所有页面都在最前面引入本文件，其它 js 通过 window.CONFIG 读取。
 */
window.CONFIG = {
  /**
   * 网关地址：
   *  - 本地开发（localhost / 127.0.0.1）直连 8080，和以前一样
   *  - 线上（经阿里云 Nginx）走同源 /api，由 Nginx 反代到网关
   *    → 同源请求，完全不需要 CORS
   */
  BASE_URL: (function () {
    var host = location.hostname;
    if (host === 'localhost' || host === '127.0.0.1' || host === '') {
      return 'http://localhost:8080';
    }
    return location.origin + '/api';
  })(),

  /** localStorage 的 key */
  TOKEN_KEY: 'mycloud_token',
  USER_KEY: 'mycloud_user',

  /** 游标分页每页条数（后端上限 20） */
  PAGE_SIZE: 10,

  /** 顶栏公告（品牌右侧轮播）：固定 3 条、每条 200 字；页面上点 ✎ 可编辑（存本机） */
  ANNOUNCEMENTS: [
    '7 个模块已全部上线：留言板、笔记本、日记本、相册、待做日程、文件分享、我的歌单。',
    '相册支持批量上传，文件分享支持直链下载。',
    '日记与日程按时间倒序排列，滚动到底部自动加载更多。'
  ],

  /** 旧版本把公告存在 localStorage 的这个 key 里；首次加载会迁移到 Redis，之后不再使用 */
  ANNOUNCEMENT_KEY: 'mycloud_announcements',

  /** 各模块接口前缀，与 myCloud.md 文档一致 */
  API: {
    auth: '/auth',
    user: '/user',
    message: '/message',
    note: '/note',
    diary: '/diary',
    album: '/album',
    todo: '/todo',
    file: '/file',
    song: '/song',
    search: '/search'
  }
};
