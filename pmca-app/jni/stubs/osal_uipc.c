/* Link-time stand-in for the camera's libosal_uipc.so (never shipped in the APK). After OpenMemories-Platform's
 * drivers/osal_uipc.c (MIT, (c) 2017 ma1co). */
int osal_free_msg(int type, void *addr) { return -1; }
int osal_snd_msg(int type, void *addr) { return -1; }
int osal_snd_sync_msg(int type, void *addr) { return -1; }
int osal_valloc_msg_wait(int type, void **addr, int len, int flag) { return -1; }
