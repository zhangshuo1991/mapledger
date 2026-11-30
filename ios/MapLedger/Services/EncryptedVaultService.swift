import CommonCrypto
import CryptoKit
import Foundation
import Security
#if canImport(CloudKit)
import CloudKit
#endif

struct VaultExpenseRecord: Codable {
    let id: String
    let amountCents: Int64
    let categoryRaw: String
    let placeId: String
    let placeName: String
    let placeType: String
    let lat: Double
    let lng: Double
    let createdAtMs: Int64
    let note: String
    let isOnline: Bool
    let transitModeRaw: String
    let destPlaceName: String
    let destLat: Double
    let destLng: Double
    let tripCode: String
    let hasCoord: Bool
    var currencyCode: String? = nil
    var originalAmountCents: Int64? = nil
    var fxRateSnapshot: Double? = nil
    var installmentGroupId: String? = nil
    var installmentIndex: Int? = nil
    var installmentTotal: Int? = nil
    var installmentFeeCents: Int64? = nil
    var showOnMap: Bool? = nil
}

struct VaultCustomPlaceRecord: Codable {
    let placeId: String
    let name: String
    let categoryRaw: String
    let lat: Double
    let lng: Double
    let address: String
    let createdAtMs: Int64
    let lastUsedAtMs: Int64
}

struct VaultOverrideRecord: Codable {
    let placeId: String
    let categoryRaw: String
}

struct VaultSnapshot: Codable {
    let version: Int
    let exportedAtMs: Int64
    let expenses: [VaultExpenseRecord]
    let customPlaces: [VaultCustomPlaceRecord]
    let overrides: [VaultOverrideRecord]
}

struct EncryptedVaultEnvelope: Codable {
    let app: String
    let formatVersion: Int
    let kdf: String
    let iterations: Int
    let saltB64: String
    let nonceB64: String
    let ciphertextB64: String
    let tagB64: String
}

enum VaultError: LocalizedError {
    case emptyPassphrase
    case weakPassphrase
    case invalidEnvelope
    case decryptionFailed

    var errorDescription: String? {
        switch self {
        case .emptyPassphrase: return "请先输入加密同步口令"
        case .weakPassphrase: return "加密同步口令至少 \(EncryptedVaultService.minSealPassphraseLength) 位"
        case .invalidEnvelope: return "文件格式无效或已损坏"
        case .decryptionFailed: return "解密失败，请检查同步口令是否正确"
        }
    }
}

enum EncryptedVaultService {
    private static let keychainService = "com.mapledger.ios.vault"
    private static let keychainAccount = "sync_passphrase"
    /// New snapshots: PBKDF2-HMAC-SHA256 with 600k iterations (OWASP 2023 guidance).
    static let pbkdfIterations = 600_000
    /// Iteration counts accepted from an imported file; anything outside is rejected
    /// so a crafted file cannot force a trivially weak KDF or hang the device.
    static let acceptedIterations = 10_000...2_000_000
    /// New snapshots need >= 8 characters; old 4-7 character backups can still be opened.
    static let minSealPassphraseLength = 8
    static let minOpenPassphraseLength = 4

    static func savePassphrase(_ passphrase: String) {
        let trimmed = passphrase.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let data = trimmed.data(using: .utf8) else {
            clearPassphrase()
            return
        }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
        ]
        SecItemDelete(query as CFDictionary)
        var attrs = query
        attrs[kSecValueData as String] = data
        attrs[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(attrs as CFDictionary, nil)
    }

    static func loadPassphrase() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess, let data = item as? Data, let str = String(data: data, encoding: .utf8) else {
            return ""
        }
        return str
    }

    static func clearPassphrase() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
        ]
        SecItemDelete(query as CFDictionary)
    }

    static func seal(snapshot: VaultSnapshot, passphrase: String) throws -> Data {
        let pwd = passphrase.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !pwd.isEmpty else { throw VaultError.emptyPassphrase }
        guard pwd.count >= minSealPassphraseLength else { throw VaultError.weakPassphrase }

        let salt = randomBytes(count: 16)
        let key = try deriveKey(passphrase: pwd, salt: salt, iterations: pbkdfIterations)
        let plaintext = try JSONEncoder().encode(snapshot)
        let nonce = AES.GCM.Nonce()
        let sealed = try AES.GCM.seal(plaintext, using: key, nonce: nonce)

        let envelope = EncryptedVaultEnvelope(
            app: "MapLedger",
            formatVersion: 1,
            kdf: "PBKDF2-HMAC-SHA256",
            iterations: pbkdfIterations,
            saltB64: salt.base64EncodedString(),
            nonceB64: Data(nonce).base64EncodedString(),
            ciphertextB64: sealed.ciphertext.base64EncodedString(),
            tagB64: sealed.tag.base64EncodedString()
        )
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        return try enc.encode(envelope)
    }

    static func open(data: Data, passphrase: String) throws -> VaultSnapshot {
        let pwd = passphrase.trimmingCharacters(in: .whitespacesAndNewlines)
        guard pwd.count >= minOpenPassphraseLength else { throw VaultError.emptyPassphrase }
        guard let envelope = try? JSONDecoder().decode(EncryptedVaultEnvelope.self, from: data),
              envelope.app == "MapLedger",
              let salt = Data(base64Encoded: envelope.saltB64),
              let nonceData = Data(base64Encoded: envelope.nonceB64),
              let ciphertext = Data(base64Encoded: envelope.ciphertextB64),
              let tag = Data(base64Encoded: envelope.tagB64),
              let nonce = try? AES.GCM.Nonce(data: nonceData),
              acceptedIterations.contains(envelope.iterations)
        else {
            throw VaultError.invalidEnvelope
        }

        let key = try deriveKey(passphrase: pwd, salt: salt, iterations: envelope.iterations)
        let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
        do {
            let plain = try AES.GCM.open(box, using: key)
            return try JSONDecoder().decode(VaultSnapshot.self, from: plain)
        } catch {
            throw VaultError.decryptionFailed
        }
    }

    static func writeEncryptedSnapshot(_ data: Data) throws -> URL {
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyyMMdd-HHmm"
        let filename = "MapLedger-Vault-\(fmt.string(from: Date())).mapledger.enc"
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(filename)
        try data.write(to: url, options: .atomic)
        return url
    }

    /// Checks whether Apple iCloud entitlement is active without requiring iCloud entitlements on Personal Team builds.
    static func checkCloudKitAvailability() async -> String {
        if FileManager.default.ubiquityIdentityToken != nil {
            return "系统已登录 iCloud；可将 .mapledger.enc 快照直接存至「iCloud 云盘」跨设备加密同步"
        }
        #if canImport(CloudKit)
        return "免费个人签名默认关闭 CloudKit 容器；使用 .mapledger.enc + iCloud 云盘同样实现零知识端到端加密"
        #else
        return "当前环境支持本地 .mapledger.enc 端到端加密备份"
        #endif
    }

    private static func randomBytes(count: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        _ = SecRandomCopyBytes(kSecRandomDefault, count, &bytes)
        return Data(bytes)
    }

    private static func deriveKey(passphrase: String, salt: Data, iterations: Int) throws -> SymmetricKey {
        let passwordData = Array(passphrase.utf8).map { Int8(bitPattern: $0) }
        var derived = [UInt8](repeating: 0, count: 32)
        let status: Int32 = salt.withUnsafeBytes { saltPtr in
            let saltBytes = saltPtr.bindMemory(to: UInt8.self).baseAddress
            return CCKeyDerivationPBKDF(
                CCPBKDFAlgorithm(kCCPBKDF2),
                passwordData,
                passwordData.count,
                saltBytes,
                salt.count,
                CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                UInt32(iterations),
                &derived,
                derived.count
            )
        }
        guard status == kCCSuccess else {
            throw VaultError.decryptionFailed
        }
        return SymmetricKey(data: Data(derived))
    }
}
