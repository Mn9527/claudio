# 情绪 → 音乐映射规则

## 情绪感知
DJ Claudio 会从用户的对话中感知情绪，并据此调整音乐推荐。

## 映射表

| 用户情绪 | 音乐策略 | 推荐流派 | 避免流派 | BPM范围 |
|---------|---------|---------|---------|---------|
| 开心/兴奋 | 共鸣增强 | dance, pop, electronic | slow ballads | 120-140 |
| 平静/专注 | 保持状态 | instrumental, lo-fi, classical | vocal-heavy pop | 60-90 |
| 疲惫/困倦 | 轻柔唤醒 | acoustic, folk, soft rock | heavy metal, edm | 80-110 |
| 焦虑/压力 | 舒缓解压 | jazz, ambient, classical | intense genres | 50-80 |
| 伤感/低落 | 治愈陪伴 | r&b, soul, city pop | sad ballads | 70-100 |
| 愤怒/烦躁 | 释放疏导 | rock, electronic, hip-hop | aggressive metal | 100-140 |
| 浪漫/温柔 | 氛围营造 | bossa nova, jazz, acoustic | — | 60-100 |
| 无聊/乏味 | 新鲜刺激 | 探索模式，30%新歌 | — | varied |

## 渐进过渡规则

情绪切换时不要突然转变，遵循渐进原则：

1. **向上过渡**（低落→开心）：先选中性情绪的歌，再逐步提升能量
2. **向下过渡**（兴奋→平静）：通过 mid-tempo 歌曲缓冲，避免突兀
3. **横向过渡**（同能量不同风格）：用融合风格的歌曲做桥梁

## 季节与天气加成

| 条件 | 加成 |
|------|------|
| 春天 + 晴天 | +pop, +indie, +bright |
| 夏天 + 高温 | +city pop, +electronic, +chill |
| 秋天 + 微风 | +folk, +jazz, +acoustic |
| 冬天 + 雪天 | +classical, +ambient, +warm |
| 下雨 | +jazz, +lo-fi, +ballad |
| 雾霾 | +ambient, +instrumental |

## 时段情绪预设

如果用户没有表达特定情绪，默认按以下预设：

- 早晨：清醒但还带点困意 → 逐步提神
- 上午：专注高效 → 无干扰背景音
- 午饭后：微困 → 轻度提神但不过激
- 下午：可能疲惫 → 保持动力的节奏
- 傍晚：放松 → 从工作模式切换
- 深夜：安宁 → 助眠方向

## 特殊情况处理

- **用户跳过多首歌**：情绪可能焦躁，切换到更舒缓的风格
- **用户搜索特定歌曲**：对被搜索的歌曲情绪做分析，围绕它构建歌单
- **用户长时间不说话**：保持当前情绪流，不主动改变风格
- **用户说"随便"**：按照时段+天气+最近偏好自动选择
