export const site = {
  name: "GazeKeep",
  /** 生产域名：分享元数据的 og:url 与图片使用绝对地址，预览部署也指向生产页。 */
  url: "https://gazekeep.rainafter.cn",
  repository: "https://github.com/IceTeacher/GazeKeep",
  releases: "https://github.com/IceTeacher/GazeKeep/releases",
  download: "https://github.com/IceTeacher/GazeKeep/releases/latest",
  feedback: "https://github.com/IceTeacher/GazeKeep/issues/24",
  docs: "https://github.com/IceTeacher/GazeKeep/blob/main/docs/product.md",
  license: "https://github.com/IceTeacher/GazeKeep/blob/main/LICENSE",
  /** 无脚本时浏览器界面色，与 tailwind.css 的 --bg 一致；脚本运行后按实际主题读取 --bg 更新。 */
  themeColor: { dark: "#09090b", light: "#fafafa" },
  /** Umami 站点 ID；脚本与上报经 edge-functions/stats 同站代理到自建实例。 */
  umamiWebsiteId: "35f452cf-4935-4581-9b9a-fac2c27cdd07",
};

/** 导航条目依次对应的页面锚点，与 `SiteContent.nav` 同序。 */
export const navigationSections = ["workflow", "backends", "privacy", "faq"] as const;
