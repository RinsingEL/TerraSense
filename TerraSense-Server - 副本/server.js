require('dotenv').config();
const express = require('express');
const bodyParser = require('body-parser');
const OpenAI = require('openai');

const app = express();
const PORT = process.env.PORT || 3000;

// 增加上传限制，防止截图太大报错
app.use(bodyParser.json({ limit: '50mb' }));

// 初始化 Kimi (Moonshot) 客户端
// Kimi 兼容 OpenAI SDK，只需要改 baseURL
const client = new OpenAI({
    apiKey: process.env.MOONSHOT_API_KEY,
    baseURL: process.env.MOONSHOT_BASE_URL,
});

// 核心接口
app.post('/analyze', async (req, res) => {
    try {
        // 1. 获取 Java 传来的数据
        // image: 纯 Base64 字符串 (不带 data:image/png;base64 前缀)
        // structureData: 结构信息的字符串
        const { image, structureData } = req.body;

        if (!image) {
            return res.status(400).json({ error: "Missing image data" });
        }

        console.log(`[TerraSense] 收到请求，正在请求 Kimi 分析...`);

        // 2. 构造 Kimi 的请求
        const completion = await client.chat.completions.create({
            model: process.env.AI_MODEL, // moonshot-v1-8k-vision-preview
            messages: [
                {
                    "role": "system",
                    "content": "你是 Minecraft 建筑架构师。你需要根据截图和元数据分析结构。请务必以纯 JSON 格式返回结果，不要包含 Markdown 代码块标记（如 ```json）。"
                },
                {
                    "role": "user",
                    "content": [
                        {
                            "type": "image_url",
                            "image_url": {
                                // 必须补全 data URI 前缀，Java端只传了 raw base64
                                "url": `data:image/png;base64,${image}`
                            }
                        },
                        {
                            "type": "text",
                            "text": `请分析这张 Minecraft 建筑截图。
                            图中有红色高亮文字标记了“连接点(Socket)”。
                            
                            输入元数据: ${structureData}
                            
                            请返回如下 JSON 格式数据：
                            {
                                "function": "建筑功能(如: 民居, 商店, 军事塔)",
                                "style": "建筑风格(如: 中世纪, 现代, 废墟)",
                                "description": "简短描述",
                                "sockets": [
                                    { 
                                        "original_name": "图中/数据中的名称",
                                        "type": "语义类型(ROAD, GARDEN, ROOF)",
                                        "facing": "朝向(north/south/east/west/up/down)",
                                        "advice": "连接建议"
                                    }
                                ]
                            }`
                        }
                    ]
                }
            ],
            // Kimi 目前对 json_object 模式支持可能不如 GPT-4o 严格，
            // 所以我们在 System Prompt 里强调了“纯 JSON”。
            temperature: 0.3, 
        });

        // 3. 处理结果
        let content = completion.choices[0].message.content;
        console.log("[TerraSense] Kimi 响应成功。");

        // 清洗一下，防止 Kimi 返回 ```json ... ```
        content = content.replace(/```json/g, '').replace(/```/g, '').trim();

        // 尝试解析，确保是 JSON
        try {
            const jsonResult = JSON.parse(content);
            res.json(jsonResult);
        } catch (e) {
            // 如果解析失败，直接返回原始文本作为一个 description
            console.warn("[TerraSense] JSON 解析失败，返回原始文本");
            res.json({ description: content, raw_error: "parse_error" });
        }

    } catch (error) {
        console.error("[TerraSense] Error:", error);
        res.status(500).json({ error: error.message });
    }
});

app.listen(PORT, () => {
    console.log(`\n🚀 TerraSense (Kimi Adapter) running on http://localhost:${PORT}`);
    console.log(`🤖 Model: ${process.env.AI_MODEL}`);
});