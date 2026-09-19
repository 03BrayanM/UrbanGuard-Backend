CREATE TABLE residential_complexes (
    id UUID PRIMARY KEY,
    name VARCHAR(150) NOT NULL CHECK (name ~ '[^[:space:]]'),
    address VARCHAR(255) NOT NULL CHECK (address ~ '[^[:space:]]'),
    city VARCHAR(120) NOT NULL CHECK (city ~ '[^[:space:]]')
);

CREATE TABLE memberships (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    CONSTRAINT uq_membership_user_complex UNIQUE (user_id, complex_id)
);

CREATE TABLE membership_roles (
    membership_id UUID NOT NULL REFERENCES memberships(id),
    role VARCHAR(32) NOT NULL CHECK (role IN ('ADMIN', 'RESIDENT', 'GUARD')),
    PRIMARY KEY (membership_id, role)
);
