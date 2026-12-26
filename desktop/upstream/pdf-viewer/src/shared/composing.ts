/**
 * Whether the key is one of the input method's, which ends a Korean letter and
 * is not for the page. WebKit ends the letter first and then tells of the key,
 * no longer as composing: only by the code 229.
 */
export const isComposing = (event: Pick<KeyboardEvent, 'isComposing' | 'keyCode'>): boolean => event.isComposing || event.keyCode === 229;
