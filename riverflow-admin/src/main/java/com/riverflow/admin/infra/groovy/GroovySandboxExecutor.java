package com.riverflow.admin.infra.groovy;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import groovy.lang.GroovyShell;
import groovy.lang.Script;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import javax.annotation.PreDestroy;
import java.util.Map;
import java.util.concurrent.*;

/**
 * Groovy 沙箱执行器
 * 带脚本缓存与超时控制，限制敏感类加载
 */
@Slf4j
@Component
public class GroovySandboxExecutor {

    /**
     * 脚本缓存：MD5 -> Script
     */
    private static final Map<String, Script> SCRIPT_CACHE = new ConcurrentHashMap<>();

    @Autowired
    private StringRedisTemplate redisTemplate;

    /**
     * 脚本执行线程池。
     * 使用 SynchronousQueue（不排队）：任务提交即分配线程执行，
     * 避免大容量队列导致 maxPoolSize 永不生效、任务排队时间被算进 future.get 超时。
     * 超过 maxPoolSize 时由 CallerRunsPolicy 在调用线程兜底执行
     */
    private final ExecutorService scriptExecutor = new ThreadPoolExecutor(
        8, 32, 60L, TimeUnit.SECONDS,
        new SynchronousQueue<>(),
        r -> {
            Thread t = new Thread(r, "groovy-script-pool");
            t.setDaemon(true);
            return t;
        },
        new ThreadPoolExecutor.CallerRunsPolicy()
    );

    /**
     * 脚本执行超时（秒）
     */
    @Value("${riverflow.groovy.timeout:5}")
    private int scriptTimeoutSeconds;

    private static final String SCRIPT_TEMPLATE_PREFIX =
        "import com.alibaba.fastjson2.JSON\n" +
        "import com.alibaba.fastjson2.JSONObject\n" +
        "import com.alibaba.fastjson2.JSONArray\n" +
        "import cn.hutool.core.util.StrUtil\n" +
        "import cn.hutool.core.date.DateUtil\n" +
        "import cn.hutool.crypto.SecureUtil\n" +
        "import cn.hutool.http.HttpUtil\n" +
        "import cn.hutool.http.HttpRequest\n" +
        "import com.riverflow.admin.infra.groovy.GroovyUtils\n" +
        "\n" +
        "def execute(Map args) {\n" +
        "    def context = args.context\n" +
        "    def ctx = args.ctx\n" +
        "    def params = args.params ?: args.ctx\n" +
        "    def instanceId = args.instanceId\n" +
        "    def redis = args.redis\n" +
        "    def utils = args.utils\n";

    /**
     * 响应脚本专属模板：绑定 output/status/desc/time/businessKey/flowCode
     * 与通用模板分开，避免这些常用变量名与业务脚本中的 def 声明冲突
     */
    private static final String RESPONSE_SCRIPT_TEMPLATE_PREFIX =
        "import com.alibaba.fastjson2.JSON\n" +
        "import com.alibaba.fastjson2.JSONObject\n" +
        "import com.alibaba.fastjson2.JSONArray\n" +
        "import cn.hutool.core.util.StrUtil\n" +
        "import cn.hutool.core.date.DateUtil\n" +
        "import cn.hutool.crypto.SecureUtil\n" +
        "import cn.hutool.http.HttpUtil\n" +
        "import cn.hutool.http.HttpRequest\n" +
        "import com.riverflow.admin.infra.groovy.GroovyUtils\n" +
        "\n" +
        "def execute(Map args) {\n" +
        "    def output = args.output\n" +
        "    def status = args.status\n" +
        "    def desc = args.desc\n" +
        "    def time = args.time\n" +
        "    def businessKey = args.businessKey\n" +
        "    def flowCode = args.flowCode\n" +
        "    def params = args.params\n" +
        "    def instanceId = args.instanceId\n" +
        "    def redis = args.redis\n" +
        "    def utils = args.utils\n";

    private static final String SCRIPT_TEMPLATE_SUFFIX = "\n}";

    /**
     * 执行脚本
     *
     * @param scriptContent Groovy 脚本内容（execute 方法体）
     * @param args          入参
     * @return 执行结果
     */
    public JSONObject execute(String scriptContent, Map<String, Object> args) {
        Object result = executeRaw(scriptContent, args);
        if (result == null) {
            return new JSONObject();
        }
        if (result instanceof JSONObject) {
            return (JSONObject) result;
        }
        return JSON.parseObject(JSON.toJSONString(result));
    }

    /**
     * 执行脚本并返回原始结果（不做 JSONObject 转换）
     * 用于响应脚本等需要返回 String / Map 的场景
     *
     * @param scriptContent Groovy 脚本内容（execute 方法体）
     * @param args          入参
     * @return 脚本返回值原样返回
     */
    public Object executeRaw(String scriptContent, Map<String, Object> args) {
        return doExecuteRaw(SCRIPT_TEMPLATE_PREFIX, scriptContent, args);
    }

    /**
     * 执行同步流程响应脚本
     * 使用专属模板，脚本内可直接使用 output/status/desc/time/businessKey/flowCode 变量
     *
     * @param scriptContent Groovy 脚本内容（execute 方法体）
     * @param args          入参
     * @return 脚本返回值原样返回（String 或 Map）
     */
    public Object executeResponseScript(String scriptContent, Map<String, Object> args) {
        return doExecuteRaw(RESPONSE_SCRIPT_TEMPLATE_PREFIX, scriptContent, args);
    }

    private Object doExecuteRaw(String templatePrefix, String scriptContent, Map<String, Object> args) {
        if (scriptContent == null || scriptContent.trim().isEmpty()) {
            throw new IllegalArgumentException("脚本内容不能为空");
        }

        // 安全检查：禁止包含危险关键字
        if (containsDangerousKeyword(scriptContent)) {
            throw new SecurityException("脚本包含非法关键字，已被拦截");
        }

        // 注入 GroovyUtils 工具类，脚本中可通过 utils 或 GroovyUtils 直接调用
        args.putIfAbsent("utils", new GroovyUtils());

        String fullScript = templatePrefix + scriptContent + SCRIPT_TEMPLATE_SUFFIX;
        String scriptMd5 = DigestUtils.md5DigestAsHex(fullScript.getBytes());

        // 编译在调用线程完成，不计入脚本执行超时：
        // 编译是平台开销（重启后首次执行触发，Windows 下类加载+磁盘IO可能达数秒），
        // 缓存命中后后续调用不再编译；计时只针对脚本本身的执行
        Script script = SCRIPT_CACHE.computeIfAbsent(scriptMd5, md5 -> {
            long compileStart = System.currentTimeMillis();
            GroovyShell shell = new GroovyShell();
            Script compiled = shell.parse(fullScript);
            log.info("Groovy脚本编译完成，耗时 {}ms", System.currentTimeMillis() - compileStart);
            return compiled;
        });

        Future<Object> future = scriptExecutor.submit(() ->
                script.invokeMethod("execute", new Object[]{args}));

        try {
            return future.get(scriptTimeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            // 超时后中断任务，避免僵尸任务继续占用线程
            future.cancel(true);
            log.error("Groovy脚本执行超时（{}秒），已中断", scriptTimeoutSeconds);
            throw new RuntimeException("脚本执行超时（最大" + scriptTimeoutSeconds + "秒），请优化脚本或联系管理员");
        } catch (Exception e) {
            log.error("Groovy 脚本执行失败: {}", e.getMessage(), e);
            throw new RuntimeException("脚本执行失败: " + e.getMessage(), e);
        }
    }

    @PreDestroy
    public void destroy() {
        scriptExecutor.shutdownNow();
        log.info("Groovy脚本执行线程池已关闭");
    }

    /**
     * 清除脚本缓存
     */
    public void clearCache() {
        SCRIPT_CACHE.clear();
        log.info("Groovy 脚本缓存已清空");
    }

    /**
     * 安全检查（增强版：覆盖反射、脚本引擎、字符串拼接绕过等）
     */
    private boolean containsDangerousKeyword(String script) {
        String lower = script.toLowerCase();
        String[] dangers = {
            // 命令执行
            "runtime.exec", "processbuilder", "system.exit",
            // 类加载与反射
            "classloader", "defineclass", "loadclass",
            "class.forname", "getmethod(", "getdeclaredmethod(", "invoke(", "newinstance(",
            ".getclass()", ".class ", ".class\n", ".class\t",
            "getruntime", "runtime.get",
            // 文件系统
            "fileinputstream", "fileoutputstream", "file.delete",
            "randomaccessfile", "filewriter", "filereader", "file.create",
            // 网络
            "socket(", "serversocket(", "url(", "httpurlconnection", "openconnection",
            // 脚本引擎与代码执行
            "eval.me", "evaluate(", "groovyshell", "scriptengine",
            "nashorn", "javascript", "compilercallback",
            // 系统信息泄露
            "system.getproperty", "system.getenv", "system.console", "system.in",
            // 线程与并发
            "thread.sleep", "thread.start", "thread.run",
            "executor", "executors.", "scheduledexecutor",
            // 进程
            "process ", "process.", "processbuilder"
        };
        for (String danger : dangers) {
            if (lower.contains(danger)) {
                log.warn("脚本包含危险关键字: {}", danger);
                return true;
            }
        }

        // 检测字符串拼接的恶意组合（如 runt + ime）
        String stripped = lower.replaceAll("[\"'\\+\\s]", "");
        if (stripped.contains("runtime") || stripped.contains("processbuilder")
                || stripped.contains("fileoutputstream") || stripped.contains("fileinputstream")) {
            log.warn("脚本可能包含字符串拼接绕过的危险调用");
            return true;
        }

        return false;
    }
}
