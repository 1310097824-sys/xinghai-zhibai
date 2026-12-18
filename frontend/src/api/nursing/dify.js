import { getToken } from '@/utils/auth'

const getBaseURL = () => import.meta.env.VITE_APP_BASE_API || ''

// 统一带上 token（接口已在后端放行，带上是为兼容后续权限收紧）
const buildHeaders = (extra = {}) => {
  const headers = { ...extra }
  const token = getToken()
  if (token) {
    headers['Authorization'] = 'Bearer ' + token
  }
  return headers
}

// 统一解析若依的 AjaxResult 结构
const parseResult = (res) => {
  if (res.code === 200) {
    return res.data
  }
  throw new Error(res.msg || '请求失败')
}

/**
 * 1. 发送对话消息（流式输出）
 * 返回原始 Response，由页面自行读取 SSE 数据流
 *
 * @param {Object} params
 * @param {String} params.query          用户提问
 * @param {String} params.conversationId 会话ID，新会话传空字符串
 * @param {String} [params.user]         终端用户标识（可选，不传由后端生成）
 */
export function sendDifyChat({ query, conversationId, user }) {
  return fetch(getBaseURL() + '/ai/dify/chat', {
    method: 'POST',
    headers: buildHeaders({ 'Content-Type': 'application/json', Accept: 'text/event-stream' }),
    body: JSON.stringify({
      query,
      conversationId: conversationId || '',
      user: user || undefined
    })
  })
}

/**
 * 2. 获取会话列表
 *
 * @param {Object} [params]
 * @param {String} [params.lastId] 上一页最后一条会话ID
 * @param {Number} [params.limit]  每页条数
 */
export function listDifyConversations(params = {}) {
  const query = new URLSearchParams()
  if (params.lastId) query.append('lastId', params.lastId)
  if (params.limit) query.append('limit', params.limit)
  const suffix = query.toString() ? '?' + query.toString() : ''
  return fetch(getBaseURL() + '/ai/dify/conversations' + suffix, {
    method: 'GET',
    headers: buildHeaders()
  })
    .then(res => res.json())
    .then(parseResult)
}

/**
 * 3. 获取会话历史消息
 *
 * @param {String} conversationId 会话ID
 * @param {Number} [limit]        每页条数
 * @param {String} [firstId]      当前页第一条消息ID
 */
export function listDifyMessages(conversationId, limit = 100, firstId) {
  const query = new URLSearchParams()
  query.append('conversationId', conversationId)
  query.append('limit', limit)
  if (firstId) query.append('firstId', firstId)
  return fetch(getBaseURL() + '/ai/dify/messages?' + query.toString(), {
    method: 'GET',
    headers: buildHeaders()
  })
    .then(res => res.json())
    .then(parseResult)
}

/**
 * 4. 删除会话
 *
 * @param {String} conversationId 会话ID
 */
export function deleteDifyConversation(conversationId) {
  return fetch(getBaseURL() + '/ai/dify/conversations/' + encodeURIComponent(conversationId), {
    method: 'DELETE',
    headers: buildHeaders()
  })
    .then(res => res.json())
    .then(parseResult)
}
