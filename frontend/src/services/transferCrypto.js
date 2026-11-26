
const DB_NAME = 'nectar-secure-keys'
const STORE_NAME = 'signing-keys'

function getKeyId(userId) {
  if (
    userId === undefined ||
    userId === null ||
    String(userId).trim() === ''
  ) {
    throw new Error('A valid user ID is required for signing-key storage.')
  }

  return `nectar-p2p-ecdsa-p256-v1-user-${String(userId)}`
}

const encoder = new TextEncoder()

function getStorageKey(userId) {
  if (
    userId === undefined ||
    userId === null ||
    String(userId).trim() === ''
  ) {
    throw new Error('A valid user ID is required for signing-key storage.')
  }

  return `nectar-p2p-ecdsa-p256-v1:user:${String(userId)}`
}
function openKeyDatabase() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, 1)

    request.onupgradeneeded = () => {
      const db = request.result

      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME)
      }
    }

    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
}

async function saveKeyPair(userId, keyPair) {
  const db = await openKeyDatabase()

  return new Promise((resolve, reject) => {
    const transaction = db.transaction(STORE_NAME, 'readwrite')

    transaction.objectStore(STORE_NAME).put(
      keyPair,
      getStorageKey(userId),
    )

    transaction.oncomplete = () => {
      db.close()
      resolve()
    }

    transaction.onerror = () => {
      db.close()
      reject(transaction.error)
    }

    transaction.onabort = () => {
      db.close()
      reject(transaction.error)
    }
  })
}

async function loadKeyPair(userId) {
  const db = await openKeyDatabase()

  return new Promise((resolve, reject) => {
    const transaction = db.transaction(STORE_NAME, 'readonly')

    const request = transaction
      .objectStore(STORE_NAME)
      .get(getStorageKey(userId))

    request.onsuccess = () => {
      const keyPair = request.result ?? null
      db.close()
      resolve(keyPair)
    }

    request.onerror = () => {
      db.close()
      reject(request.error)
    }
  })
}

function toBase64(bytes) {
  let binary = ''

  for (const byte of bytes) {
    binary += String.fromCharCode(byte)
  }

  return btoa(binary)
}

async function exportPublicKey(publicKey) {
  const publicKeyBytes = new Uint8Array(
    await crypto.subtle.exportKey('spki', publicKey),
  )

  return toBase64(publicKeyBytes)
}

export async function getStoredSigningKey(userId) {
  if (!window.crypto?.subtle) {
    throw new Error('Secure browser cryptography is unavailable.')
  }

  const existing = await loadKeyPair(userId)

  if (!existing?.privateKey || !existing?.publicKey) {
    return null
  }

  return {
    keyId: getKeyId(userId),
    keyPair: existing,
    publicKey: await exportPublicKey(existing.publicKey),
  }
}

export async function getOrCreateSigningKey(userId) {
  if (!window.crypto?.subtle) {
    throw new Error('Secure browser cryptography is unavailable.')
  }

  const existing = await getStoredSigningKey(userId)

  if (existing) {
    return {
      ...existing,
      isNew: false,
    }
  }

  const keyPair = await crypto.subtle.generateKey(
    {
      name: 'ECDSA',
      namedCurve: 'P-256',
    },
    false,
    ['sign', 'verify'],
  )

  await saveKeyPair(userId, keyPair)

  return {
    keyId: getKeyId(userId),
    keyPair,
    publicKey: await exportPublicKey(keyPair.publicKey),
    isNew: true,
  }
}

export function buildCanonicalTransferPayload({
  senderUserId,
  recipientUserId,
  amount,
  nonce,
  expiresAt,
}) {
  const fields = [
    '1.0',
    'NECTAR_P2P',
    'TRANSFER',
    String(senderUserId),
    String(recipientUserId),
    'CHIX',
    amount,
    nonce,
    expiresAt,
  ]

  if (fields.some((field) => field.includes('|'))) {
    throw new Error('Invalid canonical transfer field.')
  }

  return fields.join('|')
}

export async function signTransferPayload(privateKey, canonicalPayload) {
  const signature = await crypto.subtle.sign(
    {
      name: 'ECDSA',
      hash: 'SHA-256',
    },
    privateKey,
    encoder.encode(canonicalPayload),
  )

  return toBase64(new Uint8Array(signature))
}

export function generateTransferNonce() {
  const bytes = crypto.getRandomValues(new Uint8Array(32))

  return Array.from(bytes, (byte) =>
    byte.toString(16).padStart(2, '0'),
  ).join('')
}

export function generateIdempotencyKey() {
  return crypto.randomUUID()
}
