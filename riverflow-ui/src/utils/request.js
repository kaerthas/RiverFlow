import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/modules/user'

// 创建 axios 实例
const service = axios.create({
  baseURL: import.meta.env.VITE_APP_BASE_API || '/api',
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json'
  }
})

// 请求拦截器
service.interceptors.request.use(
  (config) => {
    const userStore = useUserStore()
    if (userStore.token) {
      config.headers['Authorization'] = 'Bearer ' + userStore.token
    }
    // form-urlencoded 自动把 data 对象转成 URLSearchParams
    const ct = config.headers['Content-Type'] || config.headers['content-type']
    if (ct && String(ct).toLowerCase().includes('x-www-form-urlencoded') && config.data && typeof config.data === 'object') {
      const usp = new URLSearchParams()
      Object.entries(config.data).forEach(([k, v]) => {
        if (v !== undefined && v !== null) {
          usp.append(k, typeof v === 'object' ? JSON.stringify(v) : String(v))
        }
      })
      config.data = usp.toString()
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

// 响应拦截器
service.interceptors.response.use(
  (response) => {
    // 文件下载等 blob 响应直接放行，由调用方自行处理
    if (response.config.responseType === 'blob') {
      return response
    }
    const res = response.data
    if (res.code !== 200) {
      ElMessage.error(res.msg || '请求失败')
      if (res.code === 401) {
        handleUnauthorized()
      }
      return Promise.reject(new Error(res.msg || '请求失败'))
    }
    return res.data
  },
  (error) => {
    const status = error.response?.status
    const msg = error.response?.data?.msg || error.message || '网络请求异常'

    if (status === 401) {
      ElMessage.error('登录已过期，请重新登录')
      handleUnauthorized()
    } else {
      ElMessage.error(msg)
    }

    return Promise.reject(error)
  }
)

/**
 * 统一处理未授权：清除 Token 并跳转登录页
 */
function handleUnauthorized() {
  const baseUrl = import.meta.env.BASE_URL || '/'
  const loginPath = `${baseUrl}login`
  // 避免在登录页循环跳转
  if (window.location.pathname === loginPath) {
    return
  }
  const userStore = useUserStore()
  userStore.clearToken()
  // 使用 window.location 进行全页跳转，避免路由守卫拦截
  window.location.href = loginPath
}

export default service
