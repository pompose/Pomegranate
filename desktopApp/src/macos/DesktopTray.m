#import <AppKit/AppKit.h>
#include <jni.h>

// AppKit owns the menu. Never block its main thread waiting for the JVM event queue.
@interface PomegranateTray : NSObject
@property(nonatomic) JavaVM *vm;
@property(nonatomic) jobject actions;
@property(nonatomic) jmethodID accept;
@property(nonatomic, strong) NSStatusItem *item;
@property(nonatomic, strong) NSMenuItem *open, *status, *speed, *stop, *quit;
@end

static PomegranateTray *tray;

@implementation PomegranateTray
- (void)notify:(jint)action {
    JNIEnv *env = NULL;
    BOOL attach = (*_vm)->GetEnv(_vm, (void **)&env, JNI_VERSION_1_8) == JNI_EDETACHED;
    if (attach && (*_vm)->AttachCurrentThreadAsDaemon(_vm, (void **)&env, NULL) != JNI_OK) return;
    if (!env) return;
    if (action < 0) {
        (*env)->DeleteGlobalRef(env, _actions);
        _actions = NULL;
    } else {
        (*env)->CallVoidMethod(env, _actions, _accept, action);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    if (attach) (*_vm)->DetachCurrentThread(_vm);
}

- (void)clicked:(NSMenuItem *)sender {
    [self notify:(jint)sender.tag];
}

- (NSMenuItem *)addItem:(NSInteger)tag {
    NSMenuItem *entry = [[NSMenuItem alloc] initWithTitle:@"" action:tag ? @selector(clicked:) : NULL keyEquivalent:@""];
    entry.target = self;
    entry.tag = tag;
    entry.enabled = tag != 0;
    [_item.menu addItem:entry];
    return entry;
}

- (void)install {
    _item = [NSStatusBar.systemStatusBar statusItemWithLength:NSVariableStatusItemLength];
    if (!_item.button) return;
    _item.menu = [NSMenu new];
    _item.menu.autoenablesItems = NO;
    _open = [self addItem:1];
    [_item.menu addItem:NSMenuItem.separatorItem];
    _status = [self addItem:0];
    _speed = [self addItem:0];
    _stop = [self addItem:2];
    [_item.menu addItem:NSMenuItem.separatorItem];
    _quit = [self addItem:3];
    [self notify:0];
}

- (void)close {
    if (_item) [NSStatusBar.systemStatusBar removeStatusItem:_item];
    [self notify:-1];
}
@end

// Both tray states follow ic_logo's round fruit and three-tipped crown in an 18 x 20 pt box.
static void drawPomegranate(BOOL online) {
    CGContextRef ctx = NSGraphicsContext.currentContext.CGContext;
    CGContextSaveGState(ctx);
    CGContextSetGrayFillColor(ctx, 0, 1);
    CGContextFillEllipseInRect(ctx, CGRectMake(1.25, 0.75, 15.5, 15.5));

    const CGPoint tips[] = {{1.55, 16.35}, {3.4, 18.35}, {5.85, 19}};
    CGContextMoveToPoint(ctx, 3.1, 14.65);
    CGContextAddLineToPoint(ctx, tips[0].x, tips[0].y);
    CGContextAddLineToPoint(ctx, 3.35, 16.6);
    CGContextAddLineToPoint(ctx, tips[1].x, tips[1].y);
    CGContextAddLineToPoint(ctx, 4.95, 17.5);
    CGContextAddLineToPoint(ctx, tips[2].x, tips[2].y);
    CGContextAddLineToPoint(ctx, 6.95, 16.75);
    CGContextAddQuadCurveToPoint(ctx, 4.85, 16.3, 3.1, 14.65);
    CGContextFillPath(ctx);
    for (int i = 0; i < 3; ++i) {
        CGContextFillEllipseInRect(ctx, CGRectMake(tips[i].x - 0.6, tips[i].y - 0.6, 1.2, 1.2));
    }

    if (online) {
        // Knock the check out of the template for both light and dark menu bars.
        CGContextSetBlendMode(ctx, kCGBlendModeClear);
        CGContextSetLineWidth(ctx, 1.9);
        CGContextSetLineCap(ctx, kCGLineCapRound);
        CGContextSetLineJoin(ctx, kCGLineJoinRound);
        CGContextMoveToPoint(ctx, 5.4, 8.6);
        CGContextAddLineToPoint(ctx, 8, 6);
        CGContextAddLineToPoint(ctx, 12.6, 11);
        CGContextStrokePath(ctx);
    }
    CGContextRestoreGState(ctx);
}

// Fixed width for normal rates keeps adjacent menu extras from jumping every second.
static NSImage *trayImage(BOOL online, NSString *status, NSString *speed) {
    NSArray<NSString *> *lines = online ? [speed componentsSeparatedByString:@"   "] : nil;
    NSDictionary *attrs = @{
        NSFontAttributeName: [NSFont monospacedDigitSystemFontOfSize:9 weight:NSFontWeightMedium],
        NSForegroundColorAttributeName: NSColor.blackColor,
    };
    CGFloat width = 18;
    if (lines.count == 2) {
        width = 22 + MAX(68, ceil(MAX([lines[0] sizeWithAttributes:attrs].width, [lines[1] sizeWithAttributes:attrs].width)));
    }
    NSImage *image = [NSImage imageWithSize:NSMakeSize(width, 20) flipped:NO drawingHandler:^BOOL(NSRect rect) {
        drawPomegranate(online);
        if (lines.count == 2) {
            [lines[0] drawAtPoint:NSMakePoint(22, 9) withAttributes:attrs];
            [lines[1] drawAtPoint:NSMakePoint(22, -1) withAttributes:attrs];
        }
        return YES;
    }];
    image.template = YES;
    image.accessibilityDescription = status;
    return image;
}

static NSString *trayString(JNIEnv *env, jstring value) {
    if (!value) return @"";
    const jchar *chars = (*env)->GetStringChars(env, value, NULL);
    if (!chars) return @"";
    NSString *text = [NSString stringWithCharacters:chars length:(*env)->GetStringLength(env, value)];
    (*env)->ReleaseStringChars(env, value, chars);
    return text;
}

JNIEXPORT void JNICALL Java_com_chow_pomegranate_MacTray_install(JNIEnv *env, jobject self, jobject actions) {
    JavaVM *vm;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK) return;
    jmethodID accept = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, actions), "accept", "(I)V");
    if (!accept) return;
    jobject callback = (*env)->NewGlobalRef(env, actions);
    if (!callback) return;
    dispatch_async(dispatch_get_main_queue(), ^{
        [tray close];
        tray = [PomegranateTray new];
        tray.vm = vm;
        tray.actions = callback;
        tray.accept = accept;
        [tray install];
    });
}

JNIEXPORT void JNICALL Java_com_chow_pomegranate_MacTray_render(JNIEnv *env, jobject self, jstring open,
    jstring quit, jstring status, jstring stop, jboolean canStop, jboolean online, jstring speed) {
    @autoreleasepool {
        NSString *openText = trayString(env, open), *quitText = trayString(env, quit);
        NSString *statusText = trayString(env, status), *stopText = trayString(env, stop);
        NSString *rate = trayString(env, speed);
        dispatch_async(dispatch_get_main_queue(), ^{
            tray.open.title = openText;
            tray.quit.title = quitText;
            tray.status.title = statusText;
            tray.stop.title = stopText;
            tray.stop.enabled = canStop;
            tray.speed.title = rate;
            tray.speed.hidden = !rate.length;
            tray.item.button.image = trayImage(online, statusText, rate);
            tray.item.button.toolTip = rate.length ? [NSString stringWithFormat:@"%@\n%@", statusText, rate] : statusText;
        });
    }
}

JNIEXPORT void JNICALL Java_com_chow_pomegranate_MacTray_close(JNIEnv *env, jobject self) {
    dispatch_async(dispatch_get_main_queue(), ^{
        [tray close];
        tray = nil;
    });
}
