import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'

const http = axios.create({
  baseURL: import.meta.env.DEV ? '/api' : '',
  timeout: 10000
})

http.interceptors.request.use(cfg => {
  const token = sessionStorage.getItem('token')
  if (token) {
    cfg.headers.Authorization = 'Bearer ' + token
  }
  return cfg
})

/**
 * F2 错误码分流：业务码 4xxx 分段（410x 参数 / 420x 状态规则 / 430x 权限 / 440x 约束安全）。
 * 默认仍以 message 为准展示，仅对需要差异化交互的码做分流，保证既有提示逻辑不被破坏。
 */
function handleBizError(body) {
  const code = body?.code
  const message = body?.message || '操作失败'
  if (code === 4302) {
    sessionStorage.removeItem('token')
    router.replace('/login')
  }
  if (code === 4401 || code === 4402) {
    // 登录锁定 / 限流：停留时间较长，提示更持久
    ElMessage.warning({ message, duration: 5000 })
  } else {
    ElMessage.error(message)
  }
}

http.interceptors.response.use(
  resp => {
    if (resp.config.responseType === 'blob') {
      return resp.data
    }
    const body = resp.data
    if (body.code !== 0) {
      handleBizError(body)
      return Promise.reject(body)
    }
    return body.data
  },
  err => {
    const status = err.response?.status
    if (status === 401) {
      sessionStorage.removeItem('token')
      router.replace('/login')
    }
    if (status === 429) {
      ElMessage.warning(err.response?.data?.message || '请求过于频繁，请稍后再试')
    } else {
      ElMessage.error(err.response?.data?.message || '网络错误')
    }
    return Promise.reject(err)
  }
)

export default http
