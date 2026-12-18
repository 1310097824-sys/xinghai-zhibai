<template>
  <div class="dify-layout">
    <!-- 左侧：会话面板 -->
    <aside class="history-panel">
      <button class="add-chat-btn" @click="addChat">+ 新增对话</button>
      <div class="history-title">历史记录</div>
      <ul class="history-list">
        <li
          v-for="item in conversations"
          :key="item.id"
          class="history-item"
          :class="{ active: item.id === currentConversationId }"
          @click="selectConversation(item)"
        >
          <span class="item-name" :title="item.name">{{ item.name || '未命名会话' }}</span>
          <span class="item-del" title="删除会话" @click.stop="handleDelete(item)">
            <svg width="14" height="14" viewBox="0 0 1024 1024" fill="none" xmlns="http://www.w3.org/2000/svg">
              <path
                d="M320 896c0 35.2 28.8 64 64 64h256c35.2 0 64-28.8 64-64V320H320v576zm576-704h-192l-32-64H352l-32 64H128v64h768v-64z"
                fill="#f56c6c"
              />
            </svg>
          </span>
        </li>
        <li v-if="!conversations.length && !loadingConversations" class="history-empty">暂无历史记录</li>
      </ul>
    </aside>

    <!-- 右侧：对话区 -->
    <section class="chat-area">
      <div class="messages" ref="messagesRef">
        <div v-if="!messages.length && !isStreaming" class="chat-empty">
          <img src="@/assets/logo/ai_log.png" class="empty-logo" alt="AI" />
          <p>您好！我是星海智伴智能助手，有什么可以帮您？</p>
        </div>

        <div v-for="(message, index) in messages" :key="index" :class="['message', message.role]">
          <span class="role" v-if="message.role === 'assistant'">
            <img src="@/assets/logo/ai_log.png" alt="AI Logo" class="ai-logo" />
          </span>
          <div class="content" v-if="message.role === 'user'">{{ message.content }}</div>
          <div v-else class="content markdown-body" v-html="renderMarkdown(message.content)"></div>
          <span
            class="typing"
            v-if="isStreaming && index === messages.length - 1 && !message.content"
          >正在思考…</span>
        </div>
      </div>

      <div class="input-area">
        <textarea
          v-model="userInput"
          @keydown="handleKeydown"
          placeholder="请输入您的问题..."
          rows="1"
          ref="inputRef"
        ></textarea>
        <button class="send-button" @click="sendMessage" :disabled="isStreaming || !userInput.trim()">
          {{ isStreaming ? '输出中' : '发送' }}
        </button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { ref, nextTick, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { marked } from 'marked'
import hljs from 'highlight.js'
import 'highlight.js/styles/github.css'
import {
  sendDifyChat,
  listDifyConversations,
  listDifyMessages,
  deleteDifyConversation
} from '@/api/nursing/dify'

// 代码块高亮
marked.setOptions({
  highlight: function (code, lang) {
    if (lang && hljs.getLanguage(lang)) {
      return hljs.highlight(code, { language: lang }).value
    }
    return hljs.highlightAuto(code).value
  }
})

const messagesRef = ref(null)
const inputRef = ref(null)
const userInput = ref('')
const isStreaming = ref(false)
const messages = ref([])
const conversations = ref([])
const currentConversationId = ref('')
const loadingConversations = ref(false)

// ==================== 工具方法 ====================

const scrollToBottom = async () => {
  await nextTick()
  if (messagesRef.value) {
    messagesRef.value.scrollTop = messagesRef.value.scrollHeight
  }
}

/**
 * 过滤模型输出中的思考过程（<think>xxx</think>），流式过程中未闭合也一并裁掉
 */
const stripThinking = (text) => {
  if (!text) return ''
  let out = text.replace(/<think(?:ing)?>[\s\S]*?<\/think(?:ing)?>/gi, '')
  // 未闭合的思考标签：从标签开始处截断
  const openIndex = out.search(/<think(?:ing)?>/i)
  if (openIndex >= 0) {
    out = out.slice(0, openIndex)
  }
  // 流式输出可能出现 "<thi" 这类半截标签，裁掉结尾的标签前缀
  const tags = ['<think>', '<thinking>']
  for (const tag of tags) {
    for (let i = tag.length - 1; i > 0; i--) {
      const prefix = tag.slice(0, i)
      if (out.toLowerCase().endsWith(prefix)) {
        out = out.slice(0, out.length - prefix.length)
        break
      }
    }
  }
  return out
}

const renderMarkdown = (text) => {
  return marked.parse(text || '')
}

// ==================== 会话列表 ====================

/**
 * 拉取会话列表
 * @param {Boolean} autoSelect 是否自动选中第一条并加载消息
 */
const refreshConversations = async (autoSelect = false) => {
  loadingConversations.value = true
  try {
    const page = await listDifyConversations({ limit: 50 })
    const list = page?.data || []
    conversations.value = list.map(item => ({
      id: item.id,
      name: item.name,
      updatedAt: item.updatedAt
    }))
    console.log('[Dify-AI] 会话列表加载完成，共', conversations.value.length, '条')

    if (!conversations.value.length) {
      startNewChat()
      return
    }
    if (autoSelect) {
      await selectConversation(conversations.value[0])
    }
  } catch (e) {
    console.error('[Dify-AI] 获取会话列表失败:', e)
    ElMessage.error(e.message || '获取会话列表失败')
  } finally {
    loadingConversations.value = false
  }
}

/**
 * 加载指定会话的历史消息
 */
const loadMessages = async (conversationId) => {
  if (!conversationId) return
  try {
    const page = await listDifyMessages(conversationId, 100)
    const list = (page?.data || []).slice().sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0))
    const result = []
    list.forEach(item => {
      if (item.query) {
        result.push({ role: 'user', content: item.query })
      }
      const answer = stripThinking(item.answer || '')
      if (answer) {
        result.push({ role: 'assistant', content: answer })
      }
    })
    messages.value = result
    console.log('[Dify-AI] 会话历史加载完成, conversationId=', conversationId, '消息数=', result.length)
    await scrollToBottom()
  } catch (e) {
    console.error('[Dify-AI] 获取会话历史消息失败:', e)
    ElMessage.error(e.message || '获取会话历史消息失败')
  }
}

// ==================== 会话操作 ====================

/** 开启一个新会话（尚未生成 Dify 会话ID） */
const startNewChat = () => {
  currentConversationId.value = ''
  messages.value = []
}

const addChat = () => {
  if (isStreaming.value) {
    ElMessage.warning('当前正在输出回答，请稍后再试')
    return
  }
  startNewChat()
  console.log('[Dify-AI] 已切换到新会话')
}

const selectConversation = async (item) => {
  if (isStreaming.value) {
    ElMessage.warning('当前正在输出回答，请稍后再试')
    return
  }
  if (item.id === currentConversationId.value) return
  currentConversationId.value = item.id
  messages.value = []
  console.log('[Dify-AI] 切换会话, conversationId=', item.id)
  await loadMessages(item.id)
}

const handleDelete = async (item) => {
  try {
    await ElMessageBox.confirm(`确定删除会话「${item.name || '未命名会话'}」吗？`, '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch (e) {
    return
  }
  try {
    await deleteDifyConversation(item.id)
    ElMessage.success('删除成功')
    console.log('[Dify-AI] 删除会话成功, conversationId=', item.id)
    if (currentConversationId.value === item.id) {
      startNewChat()
    }
    await refreshConversations(false)
    if (!conversations.value.length) {
      startNewChat()
    }
  } catch (e) {
    console.error('[Dify-AI] 删除会话失败:', e)
    ElMessage.error(e.message || '删除会话失败')
  }
}

// ==================== 发送消息（SSE 流式解析） ====================

const sendMessage = async () => {
  if (isStreaming.value) return
  const query = userInput.value.trim()
  if (!query) return

  const isNewConversation = !currentConversationId.value
  messages.value.push({ role: 'user', content: query })
  userInput.value = ''
  await scrollToBottom()

  messages.value.push({ role: 'assistant', content: '' })
  const aiIndex = messages.value.length - 1
  isStreaming.value = true
  await scrollToBottom()

  let rawAnswer = ''
  let buffer = ''
  let capturedId = ''
  let finished = false
  let streamError = ''

  try {
    console.log('[Dify-AI] 发送对话消息, conversationId=', currentConversationId.value || '(新会话)', ', query=', query)
    const response = await sendDifyChat({
      query,
      conversationId: currentConversationId.value
    })
    console.log('[Dify-AI] 对话接口响应状态:', response.status)
    if (!response.ok) {
      throw new Error('对话接口调用失败(HTTP ' + response.status + ')')
    }
    if (!response.body) {
      throw new Error('当前浏览器不支持流式响应')
    }

    // 后端异常时返回的是 JSON（AjaxResult），这里转成错误提示
    const contentType = response.headers.get('content-type') || ''
    if (!contentType.includes('text/event-stream')) {
      const text = await response.text()
      let msg = '对话接口返回异常'
      try {
        const json = JSON.parse(text)
        if (json && json.msg) msg = json.msg
      } catch (e) {
        if (text) msg = text.slice(0, 120)
      }
      throw new Error(msg)
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')

    while (!finished) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })

      // 按行解析 SSE，最后一段可能不完整，留在 buffer 里
      let lineEnd = buffer.indexOf('\n')
      while (lineEnd >= 0) {
        const line = buffer.slice(0, lineEnd).replace(/\r$/, '')
        buffer = buffer.slice(lineEnd + 1)
        lineEnd = buffer.indexOf('\n')

        if (!line.startsWith('data:')) continue
        const payload = line.slice(5).trim()
        if (!payload || payload === '[DONE]') continue

        let data
        try {
          data = JSON.parse(payload)
        } catch (e) {
          continue
        }

        // 新会话首次响应即带回 conversation_id，后续追问必须继续使用
        if (!capturedId && data.conversation_id) {
          capturedId = data.conversation_id
          console.log('[Dify-AI] 捕获会话ID:', capturedId)
        }

        if (data.event === 'agent_message' || data.event === 'message') {
          rawAnswer += data.answer || ''
          messages.value[aiIndex].content = stripThinking(rawAnswer)
          await scrollToBottom()
        } else if (data.event === 'message_end') {
          console.log('[Dify-AI] 收到 message_end，本次回答输出结束')
          finished = true
        } else if (data.event === 'error') {
          streamError = data.message || '智能体返回错误'
          console.error('[Dify-AI] 收到错误事件:', streamError)
          finished = true
        }
      }
    }
  } catch (e) {
    console.error('[Dify-AI] 流式对话异常:', e)
    streamError = e.message || '网络异常'
  } finally {
    isStreaming.value = false

    const aiMessage = messages.value[aiIndex]
    if (aiMessage) {
      if (streamError) {
        aiMessage.content = (aiMessage.content || '') + '\n\n> ⚠️ ' + streamError
      } else if (!aiMessage.content) {
        aiMessage.content = '（智能体未返回内容，请稍后重试）'
      }
    }

    // 新会话：用 Dify 返回的会话ID接管后续对话
    if (capturedId && isNewConversation) {
      currentConversationId.value = capturedId
    }

    await scrollToBottom()

    // 刷新左侧历史记录（不自动切换会话，避免打断当前对话）
    if (capturedId) {
      await refreshConversations(false)
      currentConversationId.value = capturedId
    }
  }
}

// 回车发送，Shift + 回车换行
const handleKeydown = (e) => {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

onMounted(() => {
  console.log('[Dify-AI] 页面初始化，开始加载会话列表')
  refreshConversations(true)
})
</script>

<style scoped>
.dify-layout {
  display: flex;
  height: calc(100vh - 85px);
  background: var(--bg-color, #f5f6fa);
}

/* 左侧会话面板 */
.history-panel {
  width: 220px;
  flex-shrink: 0;
  background: #f7f7fa;
  border-right: 1px solid #e0e0e0;
  padding: 1.5rem 1rem;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.add-chat-btn {
  width: 100%;
  padding: 0.7em 0;
  margin-bottom: 1.5em;
  background: #007cf0;
  color: #fff;
  border: none;
  border-radius: 0.5em;
  font-size: 1em;
  font-weight: bold;
  cursor: pointer;
  transition: background 0.2s;
}
.add-chat-btn:hover {
  background: #005fa3;
}

.history-title {
  font-weight: bold;
  font-size: 1.05em;
  margin-bottom: 1rem;
}

.history-list {
  list-style: none;
  padding: 0;
  margin: 0;
  flex: 1;
  overflow-y: auto;
}

.history-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.65em 0.6em;
  border-radius: 0.5em;
  cursor: pointer;
  transition: background 0.2s;
}
.history-item:hover {
  background: #e6f0fd;
}
.history-item.active {
  background: #e6f0fd;
  font-weight: bold;
}

.item-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.95em;
  color: #333;
}

.item-del {
  margin-left: 8px;
  display: flex;
  align-items: center;
  opacity: 0.65;
}
.item-del:hover {
  opacity: 1;
}

.history-empty {
  color: #bbb;
  font-size: 0.9em;
  padding: 0.6em;
}

/* 右侧对话区 */
.chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: #fff;
  margin: 30px;
  margin-left: 0;
  border-radius: 8px;
  overflow: hidden;
  min-width: 0;
}

.messages {
  flex: 1;
  overflow-y: auto;
  padding: 1.5rem 1.5rem 0.5rem;
  box-sizing: border-box;
}

.chat-empty {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #999;
}
.chat-empty p {
  margin-top: 1rem;
  font-size: 15px;
}
.empty-logo {
  width: 48px;
  height: 48px;
  border-radius: 10px;
}

.message {
  width: 100%;
  display: flex;
  margin-bottom: 1rem;
}
.message.user {
  justify-content: flex-end;
}
.message.user .content {
  background: #e6f0fd;
  color: #222;
  border-radius: 1em 0.2em 1em 1.25em;
  padding: 0.5em 1.2em;
  max-width: 80%;
  word-break: break-word;
  font-size: 16px;
  line-height: 26px;
}
.message.assistant {
  justify-content: flex-start;
  align-items: flex-start;
}
.message.assistant .content {
  color: #222;
  border-radius: 0.2em 1.25em 1.25em 1.25em;
  padding: 0.2em 1.2em;
  max-width: 88%;
  word-break: break-word;
  font-size: 16px;
  line-height: 26px;
  margin-left: 8px;
}
.ai-logo {
  width: 24px;
  height: 24px;
  vertical-align: top;
  border-radius: 6px;
  background: #fff;
}
.typing {
  color: #999;
  font-size: 14px;
  margin-left: 12px;
  padding-top: 6px;
}

.input-area {
  display: flex;
  gap: 0.75rem;
  align-items: flex-end;
  background: #fafbfc;
  padding: 1.2rem 1.5rem;
  border-top: 1px solid #eee;
}
textarea {
  flex: 1;
  resize: none;
  border: 1px solid #e4e7ed;
  background: #fff;
  padding: 0.75rem 1rem;
  font-size: 16px;
  line-height: 24px;
  max-height: 160px;
  border-radius: 0.75rem;
  outline: none;
  min-height: 1.5rem;
  font-family: inherit;
}
textarea:focus {
  border-color: #007cf0;
}
.send-button {
  min-width: 80px;
  height: 3rem;
  border: none;
  border-radius: 0.75rem;
  background: #007cf0;
  color: #fff;
  font-weight: bold;
  font-size: 1rem;
  cursor: pointer;
  transition: background 0.2s;
}
.send-button:disabled {
  background: #cfd4dc;
  cursor: not-allowed;
}

/* markdown 样式 */
.markdown-body :deep(p) {
  margin: 0.5em 0;
  font-size: 16px;
  line-height: 26px;
}
.markdown-body :deep(strong) {
  font-weight: 700;
}
.markdown-body :deep(ul),
.markdown-body :deep(ol) {
  padding-left: 1.5em;
  margin: 0.5em 0;
}
.markdown-body :deep(li) {
  font-size: 16px;
  line-height: 26px;
}
.markdown-body :deep(table) {
  border-collapse: collapse;
  width: 100%;
  margin: 1em 0;
}
.markdown-body :deep(th),
.markdown-body :deep(td) {
  border: 1px solid #d0d7de;
  padding: 8px 12px;
  text-align: left;
}
.markdown-body :deep(th) {
  background: #f6f8fa;
  font-weight: bold;
}
.markdown-body :deep(pre) {
  background: #f6f8fa;
  padding: 1em;
  border-radius: 6px;
  overflow-x: auto;
}
.markdown-body :deep(code) {
  font-family: 'Fira Mono', 'Consolas', 'Menlo', monospace;
}
.markdown-body :deep(blockquote) {
  margin: 0.5em 0;
  padding-left: 1em;
  border-left: 3px solid #dcdfe6;
  color: #666;
}
</style>
