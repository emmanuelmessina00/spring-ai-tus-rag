import axios from 'axios'

// Relative base; gateway proxies /api/v1/** to backend services
const api = axios.create({
  baseURL: '/api'
})

// Ensure cookies (session) are sent with requests to the gateway
api.defaults.withCredentials = true

// Store token in a variable that the interceptor can access
let authToken: string | null = null

// Add a function to set the auth token for all requests
export const setAuthToken = (token: string | null) => {
  authToken = token
  console.log('Auth token set:', token ? 'Present' : 'Not present')
}

// Add request interceptor to inject the token on every request
api.interceptors.request.use(
  (config) => {
    if (authToken) {
      config.headers.Authorization = `Bearer ${authToken}`
      console.log('Injecting Bearer token into request:', config.method?.toUpperCase(), config.url)
    } else {
      console.warn('No auth token available for request:', config.method?.toUpperCase(), config.url)
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

export default api
