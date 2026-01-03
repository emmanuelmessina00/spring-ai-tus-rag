import { useState, useRef, useEffect } from 'react'
import api from '../api/api'
import { useUser } from '../context/UserContext'

interface Message {
  role: 'user' | 'assistant'
  content: string
  timestamp: Date
}

interface ChatBotProps {
  fileIds?: string[]
  fileNames?: string[]
}

export default function ChatBot({ fileIds = [], fileNames = [] }: ChatBotProps) {
  const { user } = useUser()
  const [messages, setMessages] = useState<Message[]>([])
  const [input, setInput] = useState('')
  const [loading, setLoading] = useState(false)
  const messagesEndRef = useRef<HTMLDivElement>(null)

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' })
  }

  useEffect(() => {
    scrollToBottom()
  }, [messages])

  const handleSend = async () => {
    if (!input.trim() || !user?.sub) return

    const userMessage: Message = {
      role: 'user',
      content: input,
      timestamp: new Date()
    }

    setMessages(prev => [...prev, userMessage])
    setInput('')
    setLoading(true)

    try {
      const response = await api.post('/v1/chat', {
        question: input,
        userId: user.sub,
        fileIds: fileIds.length > 0 ? fileIds : undefined
      })

      const assistantMessage: Message = {
        role: 'assistant',
        content: response.data.answer || 'No response received.',
        timestamp: new Date()
      }

      setMessages(prev => [...prev, assistantMessage])
    } catch (error: any) {
      console.error('Chat error:', error)
      const errorMessage: Message = {
        role: 'assistant',
        content: `Error: ${error.response?.data?.message || error.message || 'Failed to get response'}`,
        timestamp: new Date()
      }
      setMessages(prev => [...prev, errorMessage])
    } finally {
      setLoading(false)
    }
  }

  const handleKeyPress = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      handleSend()
    }
  }

  const clearChat = () => {
    setMessages([])
  }

  return (
    <div style={{
      display: 'flex',
      flexDirection: 'column',
      height: '600px',
      maxWidth: '800px',
      margin: '0 auto',
      border: '1px solid #ddd',
      borderRadius: '8px',
      backgroundColor: '#fff',
      boxShadow: '0 2px 8px rgba(0,0,0,0.1)'
    }}>
      {/* Header */}
      <div style={{
        padding: '16px',
        borderBottom: '1px solid #ddd',
        backgroundColor: '#f8f9fa',
        borderRadius: '8px 8px 0 0',
        display: 'flex',
        justifyContent: 'space-between',
        alignItems: 'center'
      }}>
        <div>
          <h3 style={{ margin: 0, fontSize: '18px', fontWeight: 600 }}>🤖 InfoBot Chat</h3>
          {fileNames.length > 0 && (
            <p style={{ margin: '4px 0 0 0', fontSize: '12px', color: '#666' }}>
              📄 Querying: {fileNames.join(', ')}
            </p>
          )}
          {fileIds.length === 0 && (
            <p style={{ margin: '4px 0 0 0', fontSize: '12px', color: '#666' }}>
              💬 Querying all your documents
            </p>
          )}
        </div>
        <button
          onClick={clearChat}
          style={{
            padding: '6px 12px',
            fontSize: '12px',
            border: '1px solid #ddd',
            borderRadius: '4px',
            backgroundColor: '#fff',
            cursor: 'pointer'
          }}
        >
          Clear Chat
        </button>
      </div>

      {/* Messages */}
      <div style={{
        flex: 1,
        overflowY: 'auto',
        padding: '16px',
        display: 'flex',
        flexDirection: 'column',
        gap: '12px'
      }}>
        {messages.length === 0 && (
          <div style={{
            textAlign: 'center',
            color: '#999',
            padding: '40px 20px'
          }}>
            <p style={{ fontSize: '16px', marginBottom: '8px' }}>👋 Welcome to InfoBot Chat!</p>
            <p style={{ fontSize: '14px' }}>Ask questions about your last uploaded document.</p>
            <div style={{ marginTop: '20px', textAlign: 'left', maxWidth: '400px', margin: '20px auto 0' }}>
              <p style={{ fontSize: '13px', fontWeight: 600, marginBottom: '8px' }}>Example questions:</p>
              <ul style={{ fontSize: '12px', color: '#666', paddingLeft: '20px' }}>
                <li>What is this document about?</li>
                <li>Summarize the main points</li>
                <li>What are the key components mentioned?</li>
              </ul>
            </div>
          </div>
        )}

        {messages.map((msg, idx) => (
          <div
            key={idx}
            style={{
              display: 'flex',
              justifyContent: msg.role === 'user' ? 'flex-end' : 'flex-start'
            }}
          >
            <div
              style={{
                maxWidth: '70%',
                padding: '10px 14px',
                borderRadius: '12px',
                backgroundColor: msg.role === 'user' ? '#007bff' : '#f1f3f4',
                color: msg.role === 'user' ? '#fff' : '#000',
                wordWrap: 'break-word',
                whiteSpace: 'pre-wrap'
              }}
            >
              <div style={{ fontSize: '14px' }}>{msg.content}</div>
              <div style={{
                fontSize: '10px',
                marginTop: '4px',
                opacity: 0.7
              }}>
                {msg.timestamp.toLocaleTimeString()}
              </div>
            </div>
          </div>
        ))}

        {loading && (
          <div style={{ display: 'flex', justifyContent: 'flex-start' }}>
            <div style={{
              padding: '10px 14px',
              borderRadius: '12px',
              backgroundColor: '#f1f3f4',
              color: '#666',
              fontSize: '14px'
            }}>
              <span className="loading-dots">Thinking</span>
              <style>{`
                .loading-dots::after {
                  content: '...';
                  animation: dots 1.5s steps(4, end) infinite;
                }
                @keyframes dots {
                  0%, 20% { content: '.'; }
                  40% { content: '..'; }
                  60%, 100% { content: '...'; }
                }
              `}</style>
            </div>
          </div>
        )}

        <div ref={messagesEndRef} />
      </div>

      {/* Input */}
      <div style={{
        padding: '16px',
        borderTop: '1px solid #ddd',
        display: 'flex',
        gap: '8px'
      }}>
        <textarea
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyPress={handleKeyPress}
          placeholder="Ask a question about your documents..."
          disabled={loading}
          style={{
            flex: 1,
            padding: '10px',
            border: '1px solid #ddd',
            borderRadius: '6px',
            fontSize: '14px',
            resize: 'none',
            minHeight: '44px',
            maxHeight: '120px',
            fontFamily: 'inherit'
          }}
          rows={1}
        />
        <button
          onClick={handleSend}
          disabled={!input.trim() || loading}
          style={{
            padding: '10px 20px',
            backgroundColor: input.trim() && !loading ? '#007bff' : '#ccc',
            color: '#fff',
            border: 'none',
            borderRadius: '6px',
            cursor: input.trim() && !loading ? 'pointer' : 'not-allowed',
            fontSize: '14px',
            fontWeight: 600,
            minWidth: '80px'
          }}
        >
          {loading ? '...' : 'Send'}
        </button>
      </div>
    </div>
  )
}
