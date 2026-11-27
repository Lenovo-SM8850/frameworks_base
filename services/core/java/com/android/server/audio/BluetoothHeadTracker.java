/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.audio;

import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.ArrayMap;

import com.android.internal.annotations.GuardedBy;

import java.util.NoSuchElementException;

/** Publishes one sensor per connected Bluetooth identity on behalf of a privileged client. */
final class BluetoothHeadTracker {
    private static final int MAX_TRACKERS = 4;
    private static final int POSE_SIZE = 13;

    @GuardedBy("this")
    private final ArrayMap<IBinder, Session> mSessions = new ArrayMap<>();

    @GuardedBy("this")
    private int mUserId = UserHandle.USER_NULL;

    synchronized void setUser(int userId) {
        mUserId = userId;
        for (int i = mSessions.size() - 1; i >= 0; i--) {
            final Session session = mSessions.valueAt(i);
            if (UserHandle.getUserId(session.mUid) != userId) {
                close(session.mOwner, session.mUid);
            }
        }
    }

    private final class Session implements IBinder.DeathRecipient {
        final IBinder mOwner;
        final int mUid;
        final String mAddress;
        final long mNativeTracker;

        Session(IBinder owner, int uid, String address, long nativeTracker) {
            mOwner = owner;
            mUid = uid;
            mAddress = address;
            mNativeTracker = nativeTracker;
        }

        @Override
        public void binderDied() {
            synchronized (BluetoothHeadTracker.this) {
                if (mSessions.remove(mOwner, this)) {
                    nativeClose(mNativeTracker);
                }
            }
        }
    }

    synchronized boolean open(IBinder owner, int uid, String address, byte[] addressBytes) {
        if (UserHandle.getUserId(uid) != mUserId) {
            return false;
        }
        final Session existing = mSessions.get(owner);
        if (existing != null) {
            return existing.mUid == uid && existing.mAddress.equals(address);
        }
        if (mSessions.size() >= MAX_TRACKERS) {
            return false;
        }
        for (int i = 0; i < mSessions.size(); i++) {
            if (mSessions.valueAt(i).mAddress.equals(address)) {
                return false;
            }
        }
        final long tracker = nativeOpen(addressBytes);
        if (tracker == 0) {
            return false;
        }
        final Session session = new Session(owner, uid, address, tracker);
        try {
            owner.linkToDeath(session, 0);
        } catch (RemoteException ignored) {
            nativeClose(tracker);
            return false;
        }
        mSessions.put(owner, session);
        return true;
    }

    synchronized int getStatus(IBinder owner, int uid) {
        final Session session = mSessions.get(owner);
        if (session == null || session.mUid != uid) {
            return -1;
        }
        final int status = nativeGetStatus(session.mNativeTracker);
        if (status < 0) {
            close(owner, uid);
        }
        return status;
    }

    synchronized void sendPose(IBinder owner, int uid, byte[] pose) {
        final Session session = mSessions.get(owner);
        if (session != null && session.mUid == uid && pose != null && pose.length == POSE_SIZE) {
            nativeSendPose(session.mNativeTracker, pose);
        }
    }

    synchronized void close(IBinder owner, int uid) {
        final Session session = mSessions.get(owner);
        if (session != null && session.mUid == uid) {
            mSessions.remove(owner);
            try {
                owner.unlinkToDeath(session, 0);
            } catch (NoSuchElementException ignored) {
                // Binder already removed the death recipient.
            } finally {
                nativeClose(session.mNativeTracker);
            }
        }
    }

    private static native long nativeOpen(byte[] address);
    private static native int nativeGetStatus(long tracker);
    private static native void nativeSendPose(long tracker, byte[] pose);
    private static native void nativeClose(long tracker);
}
