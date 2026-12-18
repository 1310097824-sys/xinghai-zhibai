import { getToken } from '@/utils/auth'

// 导入文件到 RAG 知识库
export function importKnowledgeFile(file) {
  const baseURL = import.meta.env.VITE_APP_BASE_API || ''
  const formData = new FormData()
  formData.append('file', file)
  return fetch(baseURL + '/ai/knowledge/import', {
    method: 'POST',
    headers: {
      'Authorization': getToken() ? 'Bearer ' + getToken() : undefined
    },
    body: formData
  }).then(res => res.json())
}

// RAG 流式问答：先检索知识库，再结合上下文生成回答
export function sendChatMessage({ prompt, chatId }) {
  const baseURL = import.meta.env.VITE_APP_BASE_API || ''
  return fetch(baseURL + '/ai/rag-chat?prompt=' + encodeURIComponent(prompt) + '&chatId=' + chatId, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Authorization': getToken() ? 'Bearer ' + getToken() : undefined
    }
  })
}

export function getChatHistoryIds() {
  const baseURL = import.meta.env.VITE_APP_BASE_API || ''
  return fetch(baseURL + '/ai/history', {
    method: 'GET',
    headers: {
      'Content-Type': 'application/json',
      'Authorization': getToken() ? 'Bearer ' + getToken() : undefined
    }
  })
    .then(res => res.json())
    .then(res => {
      if (res.code === 200) {
        return { data: res.data || [] }
      } else {
        throw new Error(res.msg || '获取历史记录失败')
      }
    })
}

export function getChatHistoryDetail(chatId) {
  const baseURL = import.meta.env.VITE_APP_BASE_API || ''
  return fetch(baseURL + '/ai/history/' + chatId, {
    method: 'GET',
    headers: {
      'Content-Type': 'application/json',
      'Authorization': getToken() ? 'Bearer ' + getToken() : undefined
    }
  })
    .then(res => res.json())
    .then(res => {
      if (res.code === 200) {
        return res.data || []
      } else {
        throw new Error(res.msg || '获取历史对话详情失败')
      }
    })
}

export function deleteChatHistory(chatId) {
  const baseURL = import.meta.env.VITE_APP_BASE_API || ''
  return fetch(baseURL + '/ai/history/' + chatId, {
    method: 'DELETE',
    headers: {
      'Content-Type': 'application/json',
      'Authorization': getToken() ? 'Bearer ' + getToken() : undefined
    }
  }).then(res => res.json())
}