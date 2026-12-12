import { useEffect, useState } from 'react'
import { useAuth } from '../auth/AuthContext'
import { decodeJwt, type JwtClaims } from '../auth/jwt'
import { config } from '../config'
import { errorText } from '../hooks'

const SHOWN_CLAIMS = ['aud', 'iss', 'scp', 'roles', 'name', 'preferred_username', 'oid', 'tid', 'ver', 'iat', 'exp']

function ClaimsTable({ claims }: { claims: JwtClaims }) {
  return (
    <table className="claims">
      <tbody>
        {SHOWN_CLAIMS.filter((key) => key in claims).map((key) => {
          const value = claims[key]
          const text =
            (key === 'iat' || key === 'exp') && typeof value === 'number'
              ? `${value} (${new Date(value * 1000).toLocaleString('es-CL')})`
              : Array.isArray(value)
                ? value.join(' ')
                : String(value)
          return (
            <tr key={key}>
              <th className="mono">{key}</th>
              <td className="mono">{text}</td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}

/**
 * Shows the difference between the ID token (who the user is, audience = this SPA)
 * and the access token (what the user may call, audience = the API, with scopes).
 * Raw tokens are never displayed.
 */
export function SessionPage() {
  const { getIdToken, getAccessToken, user, mode } = useAuth()
  const [accessClaims, setAccessClaims] = useState<JwtClaims | null>(null)
  const [error, setError] = useState<string | null>(null)

  const idToken = getIdToken()
  const idClaims = idToken ? decodeJwt(idToken) : null

  useEffect(() => {
    getAccessToken()
      .then((token) => setAccessClaims(decodeJwt(token)))
      .catch((err: unknown) => setError(errorText(err)))
  }, [getAccessToken])

  return (
    <section>
      <h1>Sesión</h1>
      <p className="muted">
        {user?.name} · {user?.username} · modo {mode === 'entra' ? 'Microsoft Entra ID' : 'simulado'}
      </p>

      <div className="tokens">
        <div className="card">
          <h2>ID token</h2>
          <p className="muted small">
            OpenID Connect. Identifica al usuario ante el frontend. Su <code>aud</code> es el client ID de la SPA. No se
            envía a la API.
          </p>
          {idClaims ? <ClaimsTable claims={idClaims} /> : <p className="muted">No disponible.</p>}
        </div>
        <div className="card">
          <h2>Access token</h2>
          <p className="muted small">
            OAuth 2.0. Se envía como <code>Authorization: Bearer</code> a API Gateway. Su <code>aud</code> es la API y{' '}
            <code>scp</code> contiene los scopes: {config.apiScopes.join(', ') || '(sin configurar)'}.
          </p>
          {error && <p className="error-text">{error}</p>}
          {accessClaims ? (
            <ClaimsTable claims={accessClaims} />
          ) : (
            !error && <p className="muted">Obteniendo token…</p>
          )}
        </div>
      </div>
    </section>
  )
}
