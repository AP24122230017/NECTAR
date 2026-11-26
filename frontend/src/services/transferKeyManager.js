
import {
  getStoredSigningKey,
  getOrCreateSigningKey,
} from './transferCrypto'

import {
  getSigningKey,
  registerSigningKey,
} from './transfers'

// Share one initialization operation per user within this browser tab.
const initializationPromises = new Map()

async function initializeForUser(userId) {
  const serverResponse = await getSigningKey()
  const localKey = await getStoredSigningKey(userId)

  if (serverResponse.hasKey) {
    const serverKey = serverResponse.key

    if (!serverKey) {
      throw new Error(
        'The server reports an active signing key but returned no key details.',
      )
    }

    if (!localKey) {
      throw new Error(
        'A signing key exists on the server, but its private key is missing from this browser. Registration has been blocked.',
      )
    }

    if (
      serverKey.keyId !== localKey.keyId ||
      serverKey.publicKey !== localKey.publicKey
    ) {
      throw new Error(
        'The local signing key does not match the active server key. No key changes were made.',
      )
    }

    return {
      status: 'READY',
      keyPair: localKey.keyPair,
      message: 'Your existing signing key has been verified.',
    }
  }

  const signingKey =
    localKey ?? await getOrCreateSigningKey(userId)

  await registerSigningKey(
    signingKey.keyId,
    signingKey.publicKey,
  )

  return {
    status: 'REGISTERED',
    keyPair: signingKey.keyPair,
    message: 'Your signing key has been registered successfully.',
  }
}

export function initializeTransferSigningKey(userId) {
  if (
    userId === undefined ||
    userId === null ||
    String(userId).trim() === ''
  ) {
    return Promise.reject(
      new Error('A valid authenticated user is required.'),
    )
  }

  const normalizedUserId = String(userId)

  const existingPromise =
    initializationPromises.get(normalizedUserId)

  if (existingPromise) {
    return existingPromise
  }

  const initializationPromise = initializeForUser(normalizedUserId)
    .finally(() => {
      initializationPromises.delete(normalizedUserId)
    })

  initializationPromises.set(
    normalizedUserId,
    initializationPromise,
  )

  return initializationPromise
}
