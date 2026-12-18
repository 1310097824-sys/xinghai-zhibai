<template>
  <div class="chat-layout">
    <div class="history-panel">
      <button class="add-chat-btn" @click="addChat">+ 新增对话</button>
      <!-- RAG 知识库导入 -->
      <button class="import-btn" @click="triggerFileInput" :disabled="isImporting">
        {{ isImporting ? '导入中...' : '📚 导入知识库' }}
      </button>
      <input
        ref="fileInputRef"
        type="file"
        accept=".txt,.md,.markdown,.docx,.pdf"
        style="display: none"
        @change="handleFileChange"
      />
      <div v-if="importTip" class="import-tip" :class="{ success: importSuccess }">{{ importTip }}</div>
      <!-- 这里放历史记录内容 -->
      <div class="history-title">历史记录</div>
      <!-- 可用 v-for 渲染历史会话列表 -->
      <ul class="history-list">
        <li
          v-for="item in historyList"
          :key="item.id"
          class="history-item"
          :class="{ active: item.id === currentChatId }"
          @click="selectChat(item)"
          style="display: flex; align-items: center; justify-content: space-between;"
        >
          <span style="flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">{{ item.name }}</span>
          <span v-if="!isTempId(item.id)" @click.stop="handleDelete(item.id)" style="margin-left:8px;cursor:pointer;display:flex;align-items:center;">
            <svg width="14" height="14" viewBox="0 0 1024 1024" fill="none" xmlns="http://www.w3.org/2000/svg">
              <path d="M320 896c0 35.2 28.8 64 64 64h256c35.2 0 64-28.8 64-64V320H320v576zm576-704h-192l-32-64H352l-32 64H128v64h768v-64z" fill="#f56c6c"/>
            </svg>
          </span>
        </li>
      </ul>
    </div>
    <div class="ai-chat-simple" :class="{ 'dark': isDark }">
      <!-- 原有聊天内容不变 -->
      <div class="chat-main">
        <div class="messages" ref="messagesRef">
          <div
            v-for="(message, index) in messages"
            :key="index"
            :class="['message', message.role]"
          >
            <span class="role">
              <template v-if="message.role === 'user'"></template>
              <template v-else>
                <img src="@/assets/logo/ai_log.png" alt="AI Logo" class="ai-logo" />
              </template>
            </span>
            <div class="content" v-if="message.role === 'user'">{{ message.content }}</div>
            <div class="content" v-else v-html="renderMarkdown(message.content)"></div>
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
            发送
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, nextTick, onMounted } from 'vue'
import { useDark } from '@vueuse/core'
import { sendChatMessage, getChatHistoryIds, getChatHistoryDetail, deleteChatHistory, importKnowledgeFile } from '@/api/nursing/ai'
import { marked } from 'marked'
import hljs from 'highlight.js'
import 'highlight.js/styles/github.css'

// 配置 marked 使用 highlight.js
marked.setOptions({
  highlight: function (code, lang) {
    if (lang && hljs.getLanguage(lang)) {
      return hljs.highlight(code, { language: lang }).value
    }
    return hljs.highlightAuto(code).value
  }
})

const isDark = useDark()
const messagesRef = ref(null)
const inputRef = ref(null)
const userInput = ref('')
const isStreaming = ref(false)
const messages = ref([])
const currentChatId = ref(null) // 新对话时为null
const isNewChat = ref(true) // 标识是否为新对话

const historyList = ref([])

// ===== RAG 知识库导入 =====
const fileInputRef = ref(null)
const isImporting = ref(false)
const importTip = ref('')
const importSuccess = ref(false)

// 点击按钮触发文件选择
const triggerFileInput = () => {
  if (fileInputRef.value) fileInputRef.value.click()
}

// 选择文件后上传
const handleFileChange = async (event) => {
  const file = event.target.files?.[0]
  if (!file) return
  // 重置 input 以便重复选同一文件
  event.target.value = ''
  isImporting.value = true
  importTip.value = '正在解析并向量化...'
  importSuccess.value = false
  try {
    const res = await importKnowledgeFile(file)
    if (res.code === 200) {
      importTip.value = '✅ ' + (res.msg || '导入成功')
      importSuccess.value = true
    } else {
      // 后端异常信息可能很长，截断显示避免撑爆侧栏
      const msg = res.msg || '导入失败'
      importTip.value = '❌ ' + (msg.length > 80 ? msg.substring(0, 80) + '...' : msg)
    }
  } catch (e) {
    importTip.value = '❌ 导入失败，请检查后端服务'
  } finally {
    isImporting.value = false
    setTimeout(() => { importTip.value = '' }, 5000)
  }
}

// 生成唯一ID（临时ID，用于新对话）- 使用时间戳数值
const generateTempId = () => {
  return Date.now()
}

// 数据转换函数 - 适配后端返回的 {role, content} 格式
const transformHistoryData = (historyData) => {
  if (!historyData || !Array.isArray(historyData)) return []
  return historyData.map(item => ({
    role: item.role,
    content: item.content
  }))
}

// 处理历史记录数据 - 后端返回对象数组 [{id, name, messages}, ...]
const processHistoryData = (data) => {
  if (!data || !Array.isArray(data)) return []
  return data.map(item => ({
    id: item.id,
    name: item.name || ('会话 ' + String(item.id).slice(-6))
  }))
}

onMounted(async () => {
  const response = await getChatHistoryIds()
  if (response.data.length === 0) {
    // 没有历史记录，创建新对话
    const tempId = generateTempId()
    historyList.value = [{ id: tempId, name: '新会话' }]
    currentChatId.value = tempId
    isNewChat.value = true
  } else {
    // 有历史记录，默认选择第一个历史对话
    historyList.value = processHistoryData(response.data)
    currentChatId.value = historyList.value[0]?.id
    isNewChat.value = false
    // 自动加载第一个会话内容
    const detail = await getChatHistoryDetail(historyList.value[0]?.id)
    messages.value = transformHistoryData(detail)
  }
})

// 新增对话
const addChat = () => {
  // 新对话生成临时ID
  currentChatId.value = generateTempId()
  isNewChat.value = true
  historyList.value.unshift({ id: currentChatId.value, name: '新会话' })
  messages.value = []
}

// 判断是否为临时ID（新对话，未发送到后端）
// 临时ID是时间戳数字；后端返回的真实ID是字符串UUID
const isTempId = (id) => {
  return typeof id === 'number'
}

// 切换对话
const selectChat = async (item) => {
  currentChatId.value = item.id
  isNewChat.value = isTempId(item.id)
  messages.value = []
  // 只有历史会话才加载内容
  if (!isTempId(item.id)) {
    const detail = await getChatHistoryDetail(item.id)
    messages.value = transformHistoryData(detail)
  }
}

const scrollToBottom = async () => {
  await nextTick()
  if (messagesRef.value) {
    messagesRef.value.scrollTop = messagesRef.value.scrollHeight
  }
}

const sendMessage = async () => {
  if (isStreaming.value) return
  if (!userInput.value.trim()) return
  const prompt = userInput.value.trim()
  messages.value.push({ role: 'user', content: prompt })
  userInput.value = ''
  await scrollToBottom()
  const aiMsg = { role: 'assistant', content: '' }
  messages.value.push(aiMsg)
  isStreaming.value = true
  try {
    // 新对话使用临时ID，历史对话使用已有ID
    const chatId = currentChatId.value
    const response = await sendChatMessage({ prompt, chatId })
    if (!response.body) throw new Error('无流式响应')
    
    // 新对话：后端通过 X-Chat-Id 返回真实会话ID，用它替换前端临时ID
    if (isNewChat.value) {
      const newChatId = response.headers.get('X-Chat-Id') || response.headers.get('chat-id') || response.headers.get('Chat-Id')
      if (newChatId) {
        const oldTempId = currentChatId.value
        currentChatId.value = newChatId
        isNewChat.value = false
        // 替换历史列表中对应的临时项（临时ID是数字，后端返回的是字符串）
        const tempItem = historyList.value.find(item => String(item.id) === String(oldTempId))
        if (tempItem) {
          tempItem.id = newChatId
          // 用第一条用户消息作为会话名
          tempItem.name = prompt.length > 20 ? prompt.substring(0, 20) + '...' : prompt
        }
      }
    }
    
    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let accumulated = ''

    while (true) {
      try {
        const { value, done } = await reader.read()
        if (done) break
        
        // 累积新内容
        accumulated += decoder.decode(value)  // 追加新内容
        
        await nextTick(() => {
          // 更新消息，保留role并更新content
          const lastIndex = messages.value.length - 1
          messages.value[lastIndex] = {
            ...messages.value[lastIndex],
            content: accumulated
          }
        })
        await scrollToBottom()
      } catch (readError) {
        console.error('读取流错误:', readError)
        break
      }
    }

  } catch (e) {
    aiMsg.content = '抱歉，发生了错误，请稍后重试。'
  } finally {
    isStreaming.value = false
    await scrollToBottom()
    
    // 会话结束后，刷新历史列表（异步执行，不阻塞UI）
    refreshHistoryList()
  }
}

// 处理输入框回车和换行
const handleKeydown = (e) => {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault();
    sendMessage();
  }
  // Shift+Enter 默认行为为换行，无需处理
}

// 渲染markdown为html
const renderMarkdown = (text) => {
  return marked.parse(text || '')
}

// 刷新历史列表（后端直接返回正确的 id 和 name，无需猜测匹配）
const refreshHistoryList = async () => {
  try {
    const response = await getChatHistoryIds()
    if (response.data && response.data.length > 0) {
      historyList.value = processHistoryData(response.data)
    }
  } catch (error) {
    console.error('刷新历史列表失败:', error)
  }
}

// 删除时刷新逻辑
const handleDelete = async (chatId) => {
  // 只有后端的历史记录才调用删除接口
  if (!isTempId(chatId)) {
    await deleteChatHistory(chatId)
  }
  // 重新获取历史会话id
  const response = await getChatHistoryIds()
  if (response.data.length === 0) {
    // 没有历史会话，创建新对话
    const tempId = generateTempId()
    historyList.value = [{ id: tempId, name: '新会话' }]
    currentChatId.value = tempId
    isNewChat.value = true
    messages.value = []
  } else {
    historyList.value = processHistoryData(response.data)
    // 如果当前删除的是选中的会话，则切到第一个
    if (currentChatId.value === chatId) {
      currentChatId.value = historyList.value[0]?.id
      isNewChat.value = false
      messages.value = []
    }
  }
}
</script>

<style scoped>
.chat-layout {
  display: flex;
  /* width: 100vw; */
  height:calc( 100vh - 85px);
  background: var(--bg-color, #f5f6fa);
}

.history-panel {
  width: 200px;
  background: #f7f7fa;
  border-right: 1px solid #e0e0e0;
  padding: 2rem 1rem;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
}

.add-chat-btn {
  width: 100%;
  padding: 0.75em 0;
  margin-bottom: 1em;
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
.import-btn {
  width: 100%;
  padding: 0.7em 0;
  margin-bottom: 1em;
  background: #fff;
  color: #007cf0;
  border: 1px solid #007cf0;
  border-radius: 0.5em;
  font-size: 0.95em;
  font-weight: bold;
  cursor: pointer;
  transition: all 0.2s;
}
.import-btn:hover:not(:disabled) {
  background: #e6f0fd;
}
.import-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.import-tip {
  font-size: 0.8em;
  color: #f56c6c;
  margin: -0.5em 0 1em;
  line-height: 1.4;
  word-break: break-all;
}
.import-tip.success {
  color: #409eff;
}
.history-item.active {
  background: #e6f0fd;
  font-weight: bold;
}

.history-title {
  font-weight: bold;
  font-size: 1.1em;
  margin-bottom: 1.5rem;
}

.history-list {
  list-style: none;
  padding: 0;
  margin: 0;
  flex: 1;
  overflow-y: auto;
}

.history-item {
  padding: 0.75em 0.5em;
  border-radius: 0.5em;
  cursor: pointer;
  transition: background 0.2s;
}
.history-item:hover {
  background: #e6f0fd;
}
.ai-chat-simple {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: stretch;
  justify-content: flex-start;
  background: var(--bg-color, #f5f6fa);
  box-sizing: border-box;
  padding: 30px;
  font-size: 1.05rem;
}
.chat-main {
  width: 100%;
  /* max-width: 1110px; */
  min-width:800px;
  margin: 0;
  background: #fff;
  display: flex;
  flex-direction: column;
  height: 90vh; /* 放大高度 */
  min-height: 605px;
  overflow: hidden;
  border-radius:8px;
}
.messages {
  flex: 1;
  overflow-y: auto;
  padding: 0.5rem 1rem; /* 放大内边距 */
  box-sizing: border-box;
}
.message {
  width: 100%;
  display: flex;
  margin-bottom: 1rem; /* 放大间距 */
}
.message.user {
  justify-content: flex-end;
}
.message .content {
  /* 内容区域样式 */
}
.message.user .content {
  background: #e6f0fd;
  color: #222;
  border-radius: 1.0em 0.2em 1.0em 1.25em; /* 放大圆角 */
  padding: 0.50em 1.2em; /* 放大气泡内边距 */
  max-width: 90%; /* 放大最大宽度 */
  word-break: break-all;
  display: block;
  text-align: left;
  margin-left: 3rem;
  margin-right: 0;
  font-size: 16px;
}
.message.user .role {
  color: #007CF0;
  font-weight: bold;
  margin-left: 0.5em;
  margin-right: 0;
}
.message.assistant {
  display: flex;
  justify-content: flex-start;
  align-items: flex-start;
}
.message.assistant .content {
  color: #222;
  border-radius: 0.2em 1.25em 1.25em 1.25em; /* 放大圆角 */
  padding: 0.50em 1.2em; /* 放大气泡内边距 */
  max-width: 90%; /* 放大最大宽度 */
  word-break: break-all;
  display: block;
  text-align: left;
  margin-right: 3rem;
  margin-left: 8px;
  font-size: 16px;
  flex: 1;
}
.message.assistant .role {
  color: #ff9800;
  font-weight: bold;
  margin-right: 0;
  flex-shrink: 0;
}
.input-area {
  display: flex;
  gap: 0.5rem; /* 放大间距 */
  align-items: flex-end;
  background: #fafbfc;
  padding: 1.5rem 2rem; /* 放大内边距 */
  border-top: 1px solid #eee;
}
textarea {
  flex: 1;
  resize: none;
  border: none;
  background: transparent;
  padding: 1rem;
  font-size: 16px; /* 放大输入字体 */
  line-height: 24px;
  max-height: 180px;
  border-radius: 0.75rem;
  outline: none;
  min-height: 1.5rem; /* 输入框更高 */
}
.send-button {
  min-width: 80px;
  height: 3rem;
  border: none;
  border-radius: 0.75rem;
  background: #007CF0;
  color: #fff;
  font-weight: bold;
  font-size: 1.1rem;
  cursor: pointer;
  transition: background 0.2s;
}
.send-button:disabled {
  background: #ccc;
  cursor: not-allowed;
}
.dark .chat-main {
  /* background: #222; */
  color: #333;
  font-size:16px;
  line-height:26px;
}
.dark .input-area {
  /* background: #181818;
  border-top: 1px solid #333; */
}
.dark textarea {
  background: #f3f3f3;
  color: #000;
}
.dark textarea::placeholder{
  color:#ccc;
}
.ai-logo {
  width: 24px;
  height: 24px;
  vertical-align: top;
  border-radius: 6px;
  background: #fff;
}
.content p {
font-size:16px;
}
.content table {
  border-collapse: collapse;
  width: 100%;
  margin: 1em 0;
}
.content th,
.content td {
  border: 1px solid #d0d7de;
  padding: 8px 12px;
  text-align: left;
}
.content th {
  background: #f6f8fa;
  font-weight: bold;
}
.preview-area {
  background: #f6f8fa;
  border-top: 1px solid #e0e0e0;
  padding: 1.2em 2em 1.2em 2em;
  margin: 0;
}
.preview-title {
  font-weight: bold;
  margin-bottom: 0.5em;
  color: #007cf0;
}
.preview-content {
  font-size: 1em;
}
</style>
<style>
@import 'highlight.js/styles/github.css';
.preview-content pre {
  background: #f6f8fa;
  padding: 1em;
  border-radius: 6px;
  overflow-x: auto;
}
.preview-content code {
  font-family: 'Fira Mono', 'Consolas', 'Menlo', monospace;
  font-size: 1em;
}
</style>