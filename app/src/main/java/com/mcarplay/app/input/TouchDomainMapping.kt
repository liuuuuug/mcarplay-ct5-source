package com.mcarplay.app.input

/**
 * 触摸「上报域 → 视图域」自适应映射（纯计算，可单测）。
 *
 * 背景：有 HID 描述符时，触摸坐标域以描述符声明的 [TouchReports.CoordinateRange] 为准，
 * [com.mcarplay.app.carlife.mapCarLifeTouch] 会按比例铺到视频域，不需要这里介入。
 * 但部分车机的 `/info` 不给触摸描述符（或给的范围明显偏小）：此时只能退回
 * `displays[0]` 的尺寸当上报域，车机实际报到更远的坐标就会被钳在最右/最下缘——
 * 例如 24 款 CT5 的 X 逻辑上限可到 3600，而回退域只有 1896，右半屏点击全落到右边缘。
 *
 * 这里给出兜底：用观测到的上报最大值当上报域，再按比例缩到视图域。
 *
 * 三条设计约束（取自 CarPToCarL 的实车踩坑记录）：
 *
 * 1. **只用观测上限，不猜物理尺寸**。域上限来自逐帧记录的原始值（钳制前），
 *    所以它是「用户点过的最远点」，没点过边缘时偏小——只能当兜底，不能替代描述符。
 * 2. **域要按手势锁定**。观测上限会随手指移动增长，逐帧重算会让一笔拖拽中途比例跳变。
 *    调用方在 DOWN 时算一次，整笔复用（见 [TouchDomainTracker]）。
 * 3. **放大才映射，缩小的不映射**。上报域小于回退域属于正常（只点了左半边），
 *    绝不能把它放大到全屏；坏帧/解析错位导致的超大值也直接放弃映射。
 */
internal object TouchDomainMapping {
    /**
     * 判定「上报域确实更大」的余量（像素）。
     *
     * 有的车机把 `[0, w]` 当闭区间，最大值正好等于 w，这种几个像素的溢出不该触发映射，
     * 否则会把最后几个像素压缩掉，反而制造新的偏移。
     */
    const val EXPAND_MARGIN = 8

    /**
     * 上报域的上限倍数（相对视图域）。
     *
     * 超过这个倍数基本只能是坏帧/解析错位（例如两个轴的字节读反了），按它映射会把整块
     * 屏幕压成一条缝，比不映射更糟。
     */
    const val MAX_EXPAND_RATIO = 4

    /**
     * 自适应兜底总开关。
     *
     * 默认开，但只在「HID 描述符范围不可用」的回退路径生效；描述符可用时绝不介入，
     * 已验证车机的原样透传行为一行不改。
     */
    @Volatile
    var enabled: Boolean = true

    /**
     * 决定本次手势「是否映射、按多大的域映射」。
     *
     * @param viewSize 视图域尺寸（回退域跨度）
     * @param observedMax 观测到的上报坐标最大值（原始值，未被钳制）
     * @param enabled 开关是否打开；关时永远返回 [viewSize] = 不映射
     * @return 映射用的上报域；返回 [viewSize] 表示「不映射，原样透传」
     */
    fun domainFor(
        viewSize: Int,
        observedMax: Int,
        enabled: Boolean,
    ): Int {
        if (!enabled) return viewSize
        if (viewSize <= 0 || observedMax <= 0) return viewSize
        if (observedMax <= viewSize + EXPAND_MARGIN) return viewSize
        if (observedMax > viewSize * MAX_EXPAND_RATIO) return viewSize
        return observedMax
    }

    /**
     * 把单个轴的上报坐标换成视图坐标。
     *
     * 用 `viewSize - 1` 做上界，让「观测到的最大值」正好落在最后一个像素上。
     */
    fun map(
        value: Int,
        viewSize: Int,
        domain: Int,
    ): Int {
        if (viewSize <= 0 || domain <= 0 || domain == viewSize) return value
        val mapped = value.toLong() * (viewSize - 1) / domain
        return mapped.coerceIn(0L, (viewSize - 1).toLong()).toInt()
    }
}
