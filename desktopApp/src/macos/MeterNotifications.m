#import <Foundation/Foundation.h>
#import <UserNotifications/UserNotifications.h>
#include <jni.h>

@interface MeterNotificationDelegate : NSObject <UNUserNotificationCenterDelegate>
@end

@implementation MeterNotificationDelegate
- (void)userNotificationCenter:(UNUserNotificationCenter *)center
       willPresentNotification:(UNNotification *)notification
         withCompletionHandler:(void (^)(UNNotificationPresentationOptions))completion {
    completion(UNNotificationPresentationOptionBanner | UNNotificationPresentationOptionList |
               UNNotificationPresentationOptionSound);
}
@end

static UNUserNotificationCenter *meterCenter(void) {
    static MeterNotificationDelegate *delegate;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        delegate = [MeterNotificationDelegate new];
        UNUserNotificationCenter.currentNotificationCenter.delegate = delegate;
    });
    return UNUserNotificationCenter.currentNotificationCenter;
}

// Both JNI calls run on Dispatchers.IO. Never block AppKit while a prompt is visible.
JNIEXPORT jint JNICALL
Java_com_chow_pomegranate_service_electricity_MacMeterNotifications_authorization(
    JNIEnv *env, jobject self, jboolean request) {
    @autoreleasepool {
        if (NSThread.isMainThread || !NSBundle.mainBundle.bundleIdentifier) return -1;
        UNUserNotificationCenter *center = meterCenter();
        dispatch_semaphore_t done = dispatch_semaphore_create(0);
        __block jint result = -1;
        [center getNotificationSettingsWithCompletionHandler:^(UNNotificationSettings *settings) {
            if (request && settings.authorizationStatus == UNAuthorizationStatusNotDetermined) {
                [center requestAuthorizationWithOptions:UNAuthorizationOptionAlert | UNAuthorizationOptionSound
                                      completionHandler:^(BOOL granted, NSError *error) {
                    result = error ? -1 : granted;
                    dispatch_semaphore_signal(done);
                }];
                return;
            }
            result = settings.authorizationStatus == UNAuthorizationStatusDenied ? -2 :
                     (settings.authorizationStatus == UNAuthorizationStatusAuthorized ||
                      settings.authorizationStatus == UNAuthorizationStatusProvisional);
            dispatch_semaphore_signal(done);
        }];
        dispatch_time_t timeout = dispatch_time(DISPATCH_TIME_NOW, (request ? 120LL : 5LL) * NSEC_PER_SEC);
        return dispatch_semaphore_wait(done, timeout) == 0 ? result : -1;
    }
}

static NSString *meterString(JNIEnv *env, jstring value) {
    const jchar *chars = (*env)->GetStringChars(env, value, NULL);
    if (!chars) return nil;
    NSString *string = [NSString stringWithCharacters:chars length:(*env)->GetStringLength(env, value)];
    (*env)->ReleaseStringChars(env, value, chars);
    return string;
}

JNIEXPORT jboolean JNICALL
Java_com_chow_pomegranate_service_electricity_MacMeterNotifications_send(
    JNIEnv *env, jobject self, jstring identifier, jstring title, jstring message) {
    @autoreleasepool {
        if (NSThread.isMainThread || !NSBundle.mainBundle.bundleIdentifier) return JNI_FALSE;
        UNMutableNotificationContent *content = [UNMutableNotificationContent new];
        content.title = meterString(env, title);
        content.body = meterString(env, message);
        content.sound = UNNotificationSound.defaultSound;
        NSString *key = [@"meter." stringByAppendingString:meterString(env, identifier)];
        UNNotificationRequest *request = [UNNotificationRequest requestWithIdentifier:key content:content trigger:nil];
        dispatch_semaphore_t done = dispatch_semaphore_create(0);
        __block BOOL accepted = NO;
        [meterCenter() addNotificationRequest:request withCompletionHandler:^(NSError *error) {
            accepted = error == nil;
            dispatch_semaphore_signal(done);
        }];
        return dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 5LL * NSEC_PER_SEC)) == 0 && accepted;
    }
}
