/*
 * RevA6000mp — librevamp.so: one JNI call, com.reva6000mp.mods.NativeShell.exec, which hands one command line to the
 * camera's own root shell. GPLv3, see LICENSE.
 *
 * shell_exec_async below is OpenMemories-Platform's api/shell.c (MIT, (c) 2017 ma1co,
 * https://github.com/ma1co/OpenMemories-Platform), the mechanism OpenMemories-Tweak uses to start telnetd and
 * recipe-lab uses to start rlisp: an OSAL message to the boot-in task, which runs the command as root outside the
 * Android chroot. Asynchronous, no output, at most 255 characters, one command at a time (others are dropped).
 *
 * osal_valloc_msg_wait and osal_snd_msg live in the camera's libosal_uipc.so; jni/stubs/osal_uipc.c is only there
 * to link against and is never shipped.
 */
#include <jni.h>
#include <string.h>

int osal_snd_msg(int type, void *addr);
int osal_valloc_msg_wait(int type, void **addr, int len, int flag);

#define OSAL_MSG_BOOTIN 0x94020A

static int shell_exec_async(const char *cmd)
{
    int err;
    char *msg;
    if (strlen(cmd) > 255) return -1;
    err = osal_valloc_msg_wait(OSAL_MSG_BOOTIN, (void **) &msg, sizeof(int) + strlen(cmd) + 1, 1);
    if (err) return err;
    ((int *) msg)[0] = 0x940005;
    strcpy(msg + sizeof(int), cmd);
    err = osal_snd_msg(OSAL_MSG_BOOTIN, msg);
    return err;   /* async messages are not freed */
}

JNIEXPORT jint JNICALL Java_com_reva6000mp_mods_NativeShell_exec(JNIEnv *env, jclass clazz, jstring cmd)
{
    const char *c = (*env)->GetStringUTFChars(env, cmd, NULL);
    int res;
    if (!c) return -2;
    res = shell_exec_async(c);
    (*env)->ReleaseStringUTFChars(env, cmd, c);
    return res;
}
