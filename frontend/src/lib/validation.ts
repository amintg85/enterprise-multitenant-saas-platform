import { z } from 'zod'

/** Mirrors the server policy (AuthService.validatePassword); the server stays authoritative. */
export const passwordSchema = z
  .string()
  .min(12, 'Use at least 12 characters')
  .max(72, 'Use at most 72 characters')
  .refine((p) => /[A-Za-z]/.test(p) && /[^A-Za-z]/.test(p), 'Mix letters with numbers or symbols')
