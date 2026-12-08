package cn.toside.music.nativeapp.domain.media

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 封面地址升清：平台给的封面常常是 120px 缩略图，铺满 310dp 唱片会糊成色块。
 *
 * 各家规则不同，所以单独成一个纯函数：酷我按路径段给尺寸，网易按 query 参数，
 * QQ 按文件名里的 R{宽}x{高}。认不出的域名原样返回，宁可小图也不编造地址。
 */
class CoverUrlScalerTest {

    @Test
    fun `kuwo cover size segment is replaced`() {
        val url = "https://img1.kuwo.cn/star/albumcover/120/s4s15/47/939624580.jpg"

        assertThat(CoverUrlScaler.scale(url, 930))
            .isEqualTo("https://img1.kuwo.cn/star/albumcover/500/s4s15/47/939624580.jpg")
    }

    @Test
    fun `kuwo cover without size segment is left untouched`() {
        val url = "https://img1.kuwo.cn/star/albumcover/s4s15/47/939624580.jpg"

        assertThat(CoverUrlScaler.scale(url, 930)).isEqualTo(url)
    }

    @Test
    fun `netease cover gets param suffix`() {
        val url = "https://p1.music.126.net/AbCdEf==/109951163574856190.jpg"

        assertThat(CoverUrlScaler.scale(url, 930))
            .isEqualTo("$url?param=800y800")
    }

    @Test
    fun `netease cover param is rewritten instead of appended twice`() {
        val url = "https://p1.music.126.net/AbCdEf==/109951163574856190.jpg?param=200y200"

        assertThat(CoverUrlScaler.scale(url, 930))
            .isEqualTo("https://p1.music.126.net/AbCdEf==/109951163574856190.jpg?param=800y800")
    }

    @Test
    fun `qq cover size token is replaced`() {
        val url = "https://y.qq.com/music/photo_new/T002R300x300M000004f0Bbb1ZzY4h.jpg"

        assertThat(CoverUrlScaler.scale(url, 186))
            .isEqualTo("https://y.qq.com/music/photo_new/T002R300x300M000004f0Bbb1ZzY4h.jpg")
    }

    @Test
    fun `qq cover token scales up for large targets`() {
        val url = "https://y.qq.com/music/photo_new/T002R300x300M000004f0Bbb1ZzY4h.jpg"

        // 930 吸附到 800 档：宁可多取一点像素，也不要拿 500 去铺 310dp@3x 的唱片。
        assertThat(CoverUrlScaler.scale(url, 930))
            .isEqualTo("https://y.qq.com/music/photo_new/T002R800x800M000004f0Bbb1ZzY4h.jpg")
    }

    @Test
    fun `kuwo cover is capped at its largest stable size`() {
        val url = "https://img1.kuwo.cn/star/albumcover/120/s4s15/47/939624580.jpg"

        // 酷我最大只稳定供应 500 档；请求 800 会 404，加载层回退原地址后只剩 120 的糊图。
        assertThat(CoverUrlScaler.scale(url, 1600))
            .isEqualTo("https://img1.kuwo.cn/star/albumcover/500/s4s15/47/939624580.jpg")
    }

    @Test
    fun `unknown host is returned as is`() {
        val url = "https://cdn.example.com/cover.png"

        assertThat(CoverUrlScaler.scale(url, 930)).isEqualTo(url)
    }

    @Test
    fun `blank url returns null`() {
        assertThat(CoverUrlScaler.scale(null, 930)).isNull()
        assertThat(CoverUrlScaler.scale("  ", 930)).isNull()
    }

    @Test
    fun `size is snapped up to platform tier`() {
        assertThat(CoverUrlScaler.tierFor(96)).isEqualTo(120)
        assertThat(CoverUrlScaler.tierFor(126)).isEqualTo(300)
        assertThat(CoverUrlScaler.tierFor(930)).isEqualTo(800)
        // 超过最大档位时按最大档取，不拼出平台不存在的尺寸。
        assertThat(CoverUrlScaler.tierFor(4000)).isEqualTo(800)
    }

    @Test
    fun `script provided size placeholder is replaced`() {
        val url = "https://img.example.com/cover_{size}.jpg"

        assertThat(CoverUrlScaler.scale(url, 930))
            .isEqualTo("https://img.example.com/cover_800.jpg")
    }

    @Test
    fun `scaling is idempotent`() {
        val once = CoverUrlScaler.scale("https://p1.music.126.net/x.jpg", 620)
        val twice = CoverUrlScaler.scale(once, 620)

        assertThat(twice).isEqualTo(once)
    }
}
