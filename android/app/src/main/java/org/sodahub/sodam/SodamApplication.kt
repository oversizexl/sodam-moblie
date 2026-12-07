package org.sodahub.sodam

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.request.ImageResult
import coil.size.Dimension
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/**
 * 全局应用入口：为 Coil 配置高并发图片网络池、充足持久化缓存及 CDN 自适应缩略图优化。
 *
 * 背景：汽水 / libresoda 默认返回 `~tplv-*-resize:960:960.png`（单张高达 ~1.6 MB），
 * 在搜索、发现等长列表场景下会导致首屏并发流量过重与 PNG 解码卡顿。
 * 通过全局拦截器按实际渲染控件尺寸改写为轻量化 `.webp` 与对应尺寸档位，
 * 并关闭受限 `Cache-Control` 重校验、放大并发与盘缓存，可显著提速封面首帧呈现。
 */
class SodamApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        val dispatcher = Dispatcher().apply {
            maxRequests = 48
            // Coil 默认 OkHttp 每域名最多并发 5 个请求；列表页封面同域名易拥塞排队，提升到 16。
            maxRequestsPerHost = 16
        }
        val okHttpClient = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .components {
                add(DouyinImageOptimizeInterceptor())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .crossfade(160)
            .build()
    }
}

/**
 * 拦截 `douyinpic.com` 模板图片 URL，按控件实际目标像素尺寸改写为对应分辨率与 `.webp` 格式，
 * 避免列表小头像/缩略图下载 960x960 无损 PNG，同时保持全局缓存 Key 按档位复用。
 */
private class DouyinImageOptimizeInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val rawUrl = request.data as? String
        val rewritten = rawUrl?.let { rewriteDouyinCoverUrl(it, chain.size) }
        if (rewritten == null || rewritten == rawUrl) {
            return chain.proceed(request)
        }
        val nextRequest = request.newBuilder()
            .data(rewritten)
            .build()
        return chain.proceed(nextRequest)
    }

    private fun rewriteDouyinCoverUrl(url: String, size: coil.size.Size): String? {
        val match = RESIZE_TEMPLATE_REGEX.matchEntire(url) ?: return null
        val prefix = match.groupValues[1]
        val widthPx = (size.width as? Dimension.Pixels)?.px
        val heightPx = (size.height as? Dimension.Pixels)?.px
        val maxDim = listOfNotNull(widthPx, heightPx).maxOrNull() ?: Int.MAX_VALUE
        val targetDim = when {
            maxDim <= 380 -> 240
            maxDim <= 900 -> 512
            else -> 960
        }
        return "$prefix-resize:$targetDim:$targetDim.webp"
    }

    private companion object {
        val RESIZE_TEMPLATE_REGEX = Regex(
            """^(https?://[^/]*douyinpic\.com/img/.+~[^~]+)-resize:\d+:\d+\.(png|jpe?g|webp)$""",
            RegexOption.IGNORE_CASE,
        )
    }
}
