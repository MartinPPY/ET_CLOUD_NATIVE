import { describe, expect, it } from 'vitest'
import { decodeJwt } from './jwt'

describe('decodeJwt', () => {
  it('decodes a base64url payload with unicode', () => {
    const payload = btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify({ name: 'Gonzalo Ñuñoa', aud: 'api' }))))
      .replace(/=+$/, '')
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
    expect(decodeJwt(`h.${payload}.s`)).toEqual({ name: 'Gonzalo Ñuñoa', aud: 'api' })
  })

  it('returns null for malformed tokens', () => {
    expect(decodeJwt('not-a-jwt')).toBeNull()
    expect(decodeJwt('a.%%%.c')).toBeNull()
  })
})
