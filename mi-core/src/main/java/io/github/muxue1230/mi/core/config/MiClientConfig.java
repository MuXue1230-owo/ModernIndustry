package io.github.muxue1230.mi.core.config;

/**
 * 客户端配置的运行时值（主规格 8.5）。平台实现把加载器的客户端配置文件绑定到这些字段；
 * 通用代码只读这里。只影响本机显示，不影响存档和服务端。
 */
public final class MiClientConfig {
    /** 水体污染时水变色。 */
    public static volatile boolean waterTint = true;

    private MiClientConfig() {}
}
