"""Regression tests for project names and platform grouping in release notes."""
import io
import json
import os
import unittest
from unittest.mock import patch

import release_notes as notes


class ReleaseNotesTest(unittest.TestCase):
    def test_project_terms_and_unfinished_work(self):
        titles, _ = notes.summary_input([
            ('a', 'Improve teaching plan browsing and details'),
            ('b', 'Improve academic program browsing and document rendering'),
            ('c', 'Add a draft of exam screen'),
            ('d', 'release: 1.5.0'),
            ('e', 'Keep draft filters when switching tabs'),
        ])
        self.assertEqual(titles, [
            'Improve 「执行计划」 browsing and details',
            'Improve 「培养方案」 browsing and document rendering',
            'Keep draft filters when switching tabs',
        ])

    def test_historical_mistranslations_and_draft_intro(self):
        _, corrections = notes.summary_input([
            ('a', 'Redesign academic notice cards'),
            ('b', 'Restore default redirects and academic sign-in response handling'),
        ])
        content = json.dumps({'changes': [
            {'type': '改进', 'platform': '通用', 'text': '以下为发版说明草稿。'},
            {'type': '改进', 'platform': '通用', 'text': '重新设计学术通知卡片。'},
            {'type': '改进', 'platform': '通用', 'text': '重新设计教务通知卡片。'},
            {'type': '问题修复', 'platform': '通用', 'text': '修复学术登录问题。'},
        ]})
        self.assertEqual(notes.format_summary(content, corrections),
                         '### 改进\n\n- 重新设计教学通知卡片。\n\n### 问题修复\n\n- 修复教务登录问题。')

    @patch.dict(os.environ, {'DEEPSEEK_API_KEY': 'test'}, clear=True)
    @patch('urllib.request.build_opener')
    def test_platforms_and_json_request(self, opener):
        changes = [
            {'type': '问题修复', 'platform': 'iOS', 'text': '修复弹窗闪退。'},
            {'type': '新增功能', 'platform': '桌面端', 'text': '新增 MCP 服务。'},
            {'type': '新增功能', 'platform': '通用', 'text': '教学通知支持分享链接。'},
        ]
        response = {'choices': [{'finish_reason': 'stop', 'message': {'content': json.dumps({'changes': changes})}}]}
        opener.return_value.open.return_value = io.BytesIO(json.dumps(response).encode())
        summary, warning = notes.summarize([
            ('a', 'Fix iOS dialog crash'), ('b', 'Add desktop MCP server'),
            ('c', 'Add link sharing to academic notices'),
        ])
        request = json.loads(opener.return_value.open.call_args.args[0].data)
        self.assertEqual(request['response_format'], {'type': 'json_object'})
        self.assertIn('「教学通知」', request['messages'][1]['content'])
        self.assertIsNone(warning)
        self.assertEqual(summary, '### 新增功能\n\n#### 通用\n\n- 教学通知支持分享链接。\n\n'
                                  '#### 桌面端\n\n- 新增 MCP 服务。\n\n### 问题修复\n\n#### iOS\n\n- 修复弹窗闪退。')

    def test_unknown_platform_cannot_become_a_heading(self):
        with self.assertRaises(ValueError):
            notes.format_summary(json.dumps({'changes': [
                {'type': '改进', 'platform': 'Web', 'text': '更新课表。'},
            ]}), {})


if __name__ == '__main__':
    unittest.main()
