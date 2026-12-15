import { passwordSchema } from './validation'

describe('passwordSchema', () => {
  it.each([
    ['short1!', false],
    ['onlyletterslongenough', false],
    ['Correct-horse-42', true],
    ['x'.repeat(73) + '1', false],
  ])('%s -> %s', (value, ok) => {
    expect(passwordSchema.safeParse(value).success).toBe(ok)
  })
})
