#!/usr/bin/env python3
"""Builds web/dist: the page plus the app's own prompt packs, kids-rated prompts only."""
import json, os, shutil
here = os.path.dirname(os.path.abspath(__file__))
src = os.path.join(here, '../app/src/main/assets/content')
dist = os.path.join(here, 'dist')
os.makedirs(dist, exist_ok=True)
read = lambda n: [x for x in json.load(open(os.path.join(src, n + '.json'), encoding='utf-8')) if x['rating'] == 'kids']
data = {
    'likely': [x['text'] for x in read('most_likely')],
    'truth': [x['text'] for x in read('truth_or_dare') if x['type'] == 'truth'],
    'dare': [x['text'] for x in read('truth_or_dare') if x['type'] == 'dare'],
    'wyr': [[x['a'], x['b']] for x in read('would_you_rather')],
    'clues': [x['text'] for x in read('guess_clues')],
    'trivia': [[x['text'], x['answer'], x.get('alts') or []] for x in read('trivia')],
}
json.dump(data, open(os.path.join(dist, 'content.json'), 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
shutil.copy(os.path.join(here, 'index.html'), dist)
shutil.copytree(os.path.join(here, 'lang'), os.path.join(dist, 'lang'), dirs_exist_ok=True)  # language switcher and word lists
print({k: len(v) for k, v in data.items()})
