"""Run with PYTHONPATH=tests python studio/tests/key_filters.py from the root."""
from studio_fixture import fixture
from playwright.sync_api import expect


with fixture() as (s, b):
    p = b.new_page(viewport={'width': 390, 'height': 844})
    s.seed(
        [('SET', 'foo*bar', 'fixed'), ('SET', 'foo1bar', 'glob')]
        + [('SET', 't:' + str(i), str(i)) for i in range(200)]
    )
    s.login(p)
    search = p.get_by_label('Search keys')
    search.fill('foo*')
    expect(p.locator('tbody tr')).to_have_count(1)
    p.get_by_label('Search mode').select_option('Glob')
    expect(p.locator('tbody tr')).to_have_count(2)
    p.get_by_text('foo*bar').click()
    expect(p.locator('aside pre')).to_have_text('fixed')
    p.keyboard.press('/')
    expect(search).to_be_focused()
    p.get_by_label('Search mode').select_option('Prefix')
    search.fill('')
    expect(p.locator('tbody tr')).to_have_count(128)
    p.get_by_role('button', name='Next').click()
    expect(p.locator('tbody tr')).to_have_count(74)
    p.get_by_text('t:199', exact=True).click()
    expect(p.locator('aside pre')).to_have_text('199')
    p.get_by_role('button', name='JSON').click()
    s.seed([('SET', 't:199', 'updated')])
    expect(p.locator('aside pre')).to_have_text('updated', timeout=2500)
