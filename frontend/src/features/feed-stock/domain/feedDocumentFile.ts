export const FEED_DOCUMENT_ACCEPT = 'application/pdf,image/jpeg,.pdf,.jpg,.jpeg'
export const FEED_DOCUMENT_MAX_BYTES = 10 * 1024 * 1024

function detectFeedDocumentMime(file: File): 'application/pdf' | 'image/jpeg' | null {
  const mime = file.type.trim().toLowerCase()
  if (mime === 'application/pdf') return 'application/pdf'
  if (mime === 'image/jpeg' || mime === 'image/jpg' || mime === 'image/pjpeg') return 'image/jpeg'
  if (mime === '' || mime === 'application/octet-stream') {
    const lowerName = file.name.trim().toLowerCase()
    if (lowerName.endsWith('.pdf')) return 'application/pdf'
    if (lowerName.endsWith('.jpg') || lowerName.endsWith('.jpeg')) return 'image/jpeg'
  }
  return null
}

/**
 * Validates a feed receipt/adjustment/payment document (PDF or JPG, <= 10 MB) and normalizes browser MIME quirks
 * such as `image/jpg` or empty `file.type` so the backend's strict Content-Type check accepts valid files.
 */
export function prepareFeedDocumentFile(file: File): { file: File; error: null } | { file: null; error: string } {
  if (file.size > FEED_DOCUMENT_MAX_BYTES) {
    return { file: null, error: `${file.name}: tệp vượt quá 10 MB.` }
  }
  const mime = detectFeedDocumentMime(file)
  if (!mime) {
    return { file: null, error: `${file.name}: chỉ chấp nhận PDF hoặc JPG.` }
  }
  if (file.type === mime) {
    return { file, error: null }
  }
  return {
    file: new File([file], file.name, { type: mime, lastModified: file.lastModified }),
    error: null,
  }
}
